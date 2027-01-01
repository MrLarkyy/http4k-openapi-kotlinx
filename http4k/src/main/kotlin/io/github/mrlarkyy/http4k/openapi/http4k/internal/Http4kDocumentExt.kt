package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.http4k.contract.openapi.v3.ApiPath
import org.http4k.contract.openapi.v3.BodyContent

private const val DESCRIPTION = "description"

private val OPERATIONS = setOf("get", "put", "post", "delete", "options", "head", "patch", "trace", "query")

private val ANY_OBJECT = JsonObject(mapOf("type" to JsonPrimitive("object")))

/**
 * This document, as http4k assembled it from [paths] and [webhooks], without what makes it invalid: `description`
 * members without a value and empty `required` lists in schemas, which http4k 6.0.0.0 writes, and the `oneOf` of several
 * examples of one body, which the examples themselves can fail and which has no branches for forms. Only the places
 * where http4k puts them are visited, so examples and extensions stay as they are.
 *
 * The JSON of a body does not tell whether its `oneOf` joins several examples or is the schema of its only one, so that
 * is read from [paths] and [webhooks], which have the same keys as the document.
 */
internal fun JsonObject.repaired(
    paths: Map<String, Map<String, ApiPath<JsonElement>>>,
    webhooks: Map<String, Map<String, ApiPath<JsonElement>>>,
): JsonObject =
    updated("tags") { tags -> tags.eachElement { it.withoutNullDescription() } }
        .updated("paths") { items -> items.eachEntry { path, item -> item.repairedPathItem(paths[path]) } }
        .updated("webhooks") { items -> items.eachEntry { name, item -> item.repairedPathItem(webhooks[name]) } }
        .updated("components") { components ->
            (components as? JsonObject)?.updated("schemas") { schemas -> schemas.eachValue { it.withoutEmptyRequired() } }
                ?: components
        }

/**
 * This schema without empty `required` lists, which OpenAPI 3.0 does not allow, in it and in the schemas below it.
 * Only members that hold schemas are followed, so examples, defaults and extensions stay as they are.
 */
internal fun JsonElement.withoutEmptyRequired(): JsonElement {
    val schema = this as? JsonObject ?: return this
    val required = schema["required"] as? JsonArray
    val kept = if (required != null && required.isEmpty()) JsonObject(schema - "required") else schema
    return kept
        .updated("properties") { properties -> properties.eachValue { it.withoutEmptyRequired() } }
        .updated("items") { it.withoutEmptyRequired() }
        .updated("additionalProperties") { it.withoutEmptyRequired() }
        .updated("not") { it.withoutEmptyRequired() }
        .updated("allOf") { branches -> branches.eachElement { it.withoutEmptyRequired() } }
        .updated("anyOf") { branches -> branches.eachElement { it.withoutEmptyRequired() } }
        .updated("oneOf") { branches -> branches.eachElement { it.withoutEmptyRequired() } }
}

private fun JsonElement.repairedPathItem(operations: Map<String, ApiPath<JsonElement>>?): JsonElement {
    val item = withoutNullDescription() as? JsonObject ?: return this
    return item.eachEntry { key, value -> if (key in OPERATIONS) value.repairedOperation(operations?.get(key)) else value }
}

private fun JsonElement.repairedOperation(source: ApiPath<JsonElement>?): JsonElement {
    val operation = withoutNullDescription() as? JsonObject ?: return this
    return operation
        .updated("parameters") { parameters -> parameters.eachElement { it.repairedParameter() } }
        .updated("requestBody") { it.repairedBody((source as? ApiPath.WithBody)?.requestBody?.content) }
        .updated("responses") { responses ->
            responses.eachEntry { status, response -> response.repairedBody(source?.responses?.get(status)?.content) }
        }.updated("callbacks") { callbacks ->
            callbacks.eachEntry { name, callback ->
                val items = source?.callbacks?.get(name)?.mapKeys { (uri, _) -> uri.toString() }
                callback.eachEntry { uri, item -> item.repairedPathItem(items?.get(uri)) }
            }
        }
}

private fun JsonElement.repairedParameter(): JsonElement {
    val parameter = withoutNullDescription() as? JsonObject ?: return this
    return parameter.updated("schema") { it.withoutEmptyRequired() }
}

/** A request body or a response, whose media types http4k wrote from [contents]. */
private fun JsonElement.repairedBody(contents: Map<String, BodyContent>?): JsonElement {
    val body = withoutNullDescription() as? JsonObject ?: return this
    return body.updated("content") { content -> content.eachEntry { type, media -> media.repairedMediaType(contents?.get(type)) } }
}

private fun JsonElement.repairedMediaType(source: BodyContent?): JsonElement {
    val mediaType = this as? JsonObject ?: return this
    return mediaType.updated("schema") { schema ->
        val joined = if (source is BodyContent.OneOfSchemaContent<*>) schema.withoutExampleUnion() else schema
        joined.withoutNullPropertyDescriptions().withoutEmptyRequired()
    }
}

/**
 * http4k joins the schemas of the examples of one body with `oneOf`, which a value matching two of them fails. It leaves
 * forms out and does not expose their fields, so a union without branches becomes a schema that accepts any object.
 */
private fun JsonElement.withoutExampleUnion(): JsonElement {
    val branches = (this as? JsonObject)?.get("oneOf") as? JsonArray ?: return this
    val distinct = branches.distinct()
    return when (distinct.size) {
        0 -> ANY_OBJECT
        1 -> distinct.single()
        else -> JsonObject(mapOf("anyOf" to JsonArray(distinct)))
    }
}

/** The fields of a form are the properties of its schema. */
private fun JsonElement.withoutNullPropertyDescriptions(): JsonElement {
    val schema = this as? JsonObject ?: return this
    return schema.updated("properties") { properties -> properties.eachValue { it.withoutNullDescription() } }
}

private fun JsonElement.withoutNullDescription(): JsonElement =
    if (this is JsonObject && this[DESCRIPTION] == JsonNull) JsonObject(this - DESCRIPTION) else this

/** This object with the member [key], if it has one, replaced by [update] of it, in the same place. */
private fun JsonObject.updated(
    key: String,
    update: (JsonElement) -> JsonElement,
): JsonObject {
    val value = this[key] ?: return this
    return JsonObject(this + (key to update(value)))
}

private fun JsonElement.eachValue(update: (JsonElement) -> JsonElement): JsonElement = eachEntry { _, value -> update(value) }

private fun JsonElement.eachEntry(update: (String, JsonElement) -> JsonElement): JsonElement =
    if (this is JsonObject) JsonObject(mapValues { (key, value) -> update(key, value) }) else this

private fun JsonElement.eachElement(update: (JsonElement) -> JsonElement): JsonElement =
    if (this is JsonArray) JsonArray(map(update)) else this
