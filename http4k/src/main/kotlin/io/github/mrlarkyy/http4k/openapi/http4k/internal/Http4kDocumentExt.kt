package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

private const val DESCRIPTION = "description"

private val OPERATIONS = setOf("get", "put", "post", "delete", "options", "head", "patch", "trace", "query")

/**
 * This document, as http4k assembled it, without what makes it invalid: `description` members without a value and empty
 * `required` lists in schemas, which http4k 6.0.0.0 writes, and the `oneOf` of several examples of one body, which the
 * examples themselves can fail. Only the places where http4k puts them are visited, so examples and extensions stay as
 * they are.
 */
internal fun JsonObject.repaired(): JsonObject =
    updated("tags") { tags -> tags.eachElement { it.withoutNullDescription() } }
        .updated("paths") { paths -> paths.eachValue { it.repairedPathItem() } }
        .updated("webhooks") { webhooks -> webhooks.eachValue { it.repairedPathItem() } }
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

private fun JsonElement.repairedPathItem(): JsonElement {
    val item = withoutNullDescription() as? JsonObject ?: return this
    return JsonObject(item.mapValues { (key, value) -> if (key in OPERATIONS) value.repairedOperation() else value })
}

private fun JsonElement.repairedOperation(): JsonElement {
    val operation = withoutNullDescription() as? JsonObject ?: return this
    return operation
        .updated("parameters") { parameters -> parameters.eachElement { it.repairedParameter() } }
        .updated("requestBody") { it.repairedBody() }
        .updated("responses") { responses -> responses.eachValue { it.repairedBody() } }
        .updated("callbacks") { callbacks ->
            callbacks.eachValue { callback -> callback.eachValue { it.repairedPathItem() } }
        }
}

private fun JsonElement.repairedParameter(): JsonElement {
    val parameter = withoutNullDescription() as? JsonObject ?: return this
    return parameter.updated("schema") { it.withoutEmptyRequired() }
}

/** A request body or a response. */
private fun JsonElement.repairedBody(): JsonElement {
    val body = withoutNullDescription() as? JsonObject ?: return this
    return body.updated("content") { content -> content.eachValue { it.repairedMediaType() } }
}

private fun JsonElement.repairedMediaType(): JsonElement {
    val mediaType = this as? JsonObject ?: return this
    return mediaType.updated("schema") { it.withoutExampleUnion().withoutNullPropertyDescriptions().withoutEmptyRequired() }
}

/**
 * http4k joins the schemas of the examples of one body with `oneOf`, which a value matching two of them fails. A
 * `oneOf` with a `discriminator` has a second member and is not touched.
 */
private fun JsonElement.withoutExampleUnion(): JsonElement {
    val schema = this as? JsonObject ?: return this
    val branches = schema["oneOf"] as? JsonArray
    if (schema.size != 1 || branches == null) return this
    val distinct = branches.distinct()
    return distinct.singleOrNull() ?: JsonObject(mapOf("anyOf" to JsonArray(distinct)))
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

private fun JsonElement.eachValue(update: (JsonElement) -> JsonElement): JsonElement =
    if (this is JsonObject) JsonObject(mapValues { (_, value) -> update(value) }) else this

private fun JsonElement.eachElement(update: (JsonElement) -> JsonElement): JsonElement =
    if (this is JsonArray) JsonArray(map(update)) else this
