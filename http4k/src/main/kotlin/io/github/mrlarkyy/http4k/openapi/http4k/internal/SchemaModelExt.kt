package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Prefix of every schema reference in an OpenAPI 3 document. */
internal const val SCHEMA_REF_PREFIX = "#/components/schemas/"

/** A reference to the schema called [name]. */
internal fun schemaRef(name: String): JsonObject = buildJsonObject { put("\$ref", SCHEMA_REF_PREFIX + name) }

/** This model with every definition name it refers to replaced by [refName] of it. */
internal fun SchemaModel.renamed(refName: (String) -> String): SchemaModel =
    when (this) {
        is SchemaModel.Primitive, is SchemaModel.Enum, is SchemaModel.Override, SchemaModel.Unknown -> this
        is SchemaModel.Ref -> SchemaModel.Ref(refName(name))
        is SchemaModel.Array -> SchemaModel.Array(items.renamed(refName))
        is SchemaModel.Dictionary -> SchemaModel.Dictionary(values.renamed(refName))
        is SchemaModel.OneOf -> copy(mapping = mapping.mapValues { (_, name) -> refName(name) })
        is SchemaModel.Variant -> copy(ref = refName(ref))
        is SchemaModel.Alias -> copy(use = use.renamed(refName))
        is SchemaModel.Object -> copy(properties = properties.mapValues { (_, property) -> property.renamed(refName) })
    }

private fun SchemaModel.Property.renamed(refName: (String) -> String): SchemaModel.Property = copy(schema = schema.renamed(refName))

/** This document with every `$ref` of the schemas in its paths and webhooks replaced as [refs] says. */
internal fun JsonObject.withRenamedOperationRefs(refs: Map<String, String>): JsonObject {
    val renamed =
        listOf("paths", "webhooks").mapNotNull { section ->
            val items = this[section] as? JsonObject ?: return@mapNotNull null
            // By entry, as a webhook may be called like one of the keys that are treated specially below.
            section to JsonObject(items.mapValues { (_, item) -> item.withRenamedRefs(refs) })
        }
    return JsonObject(this + renamed)
}

// The values of these schema keywords are data, in which a `$ref` key refers to nothing.
private val SCHEMA_DATA_KEYWORDS = setOf("default", "enum", "const")

// Examples are data wherever they are, the other keywords only in a schema: `default` is also a response.
private fun isData(
    key: String,
    inSchema: Boolean,
): Boolean = key == "example" || key == "examples" || (inSchema && key in SCHEMA_DATA_KEYWORDS)

/**
 * This document node with every `$ref` of a schema under a `schema` key replaced as [refs] says. Examples, defaults
 * and enum values are data and stay as they are.
 */
internal fun JsonElement.withRenamedRefs(
    refs: Map<String, String>,
    inSchema: Boolean = false,
): JsonElement =
    when (this) {
        is JsonObject -> {
            JsonObject(
                mapValues { (key, value) ->
                    when {
                        // A property may be called like a keyword.
                        inSchema && key == "properties" && value is JsonObject -> {
                            JsonObject(value.mapValues { (_, property) -> property.withRenamedRefs(refs, true) })
                        }

                        !inSchema && key == "callbacks" && value is JsonObject -> {
                            // By entry, as the names are the user's.
                            JsonObject(value.mapValues { (_, callback) -> callback.withRenamedCallbackRefs(refs) })
                        }

                        isData(key, inSchema) -> {
                            value
                        }

                        inSchema && key == "\$ref" && value is JsonPrimitive -> {
                            refs[value.content]?.let(::JsonPrimitive) ?: value
                        }

                        else -> {
                            value.withRenamedRefs(refs, inSchema || key == "schema")
                        }
                    }
                },
            )
        }

        is JsonArray -> {
            JsonArray(map { it.withRenamedRefs(refs, inSchema) })
        }

        else -> {
            this
        }
    }

// A callback maps expressions to path items, which are walked like those of the document.
private fun JsonElement.withRenamedCallbackRefs(refs: Map<String, String>): JsonElement =
    if (this is JsonObject) JsonObject(mapValues { (_, item) -> item.withRenamedRefs(refs) }) else this

/** Adds to [names] the component names that the schemas in the paths and webhooks of this document refer to. */
internal fun JsonObject.collectOperationSchemaNames(names: MutableList<String>) {
    for (section in listOf("paths", "webhooks")) {
        (this[section] as? JsonObject)?.values?.forEach { it.collectSchemaNames(names) }
    }
}

/**
 * Adds to [names] the component names that this node refers to under a `schema` key, or anywhere when it is a schema
 * itself ([inSchema]). Examples are data, but a property may be called like the keyword.
 */
internal fun JsonElement.collectSchemaNames(
    names: MutableList<String>,
    inSchema: Boolean = false,
) {
    when (this) {
        is JsonObject -> {
            forEach { (key, value) ->
                when {
                    inSchema && key == "properties" && value is JsonObject -> {
                        value.values.forEach { it.collectSchemaNames(names, true) }
                    }

                    !inSchema && key == "callbacks" && value is JsonObject -> {
                        value.values.forEach { callback ->
                            (callback as? JsonObject)?.values?.forEach { it.collectSchemaNames(names) }
                        }
                    }

                    isData(key, inSchema) -> {}

                    inSchema && key == "\$ref" && value is JsonPrimitive -> {
                        if (value.content.startsWith(SCHEMA_REF_PREFIX)) names.add(value.content.removePrefix(SCHEMA_REF_PREFIX))
                    }

                    else -> {
                        value.collectSchemaNames(names, inSchema || key == "schema")
                    }
                }
            }
        }

        is JsonArray -> {
            forEach { it.collectSchemaNames(names, inSchema) }
        }

        else -> {}
    }
}

/**
 * Renders this model as a JSON schema node of [form]. [refName] maps the model's definition names to the names used in
 * the document and [defaults] holds the default values of an object's properties. An empty `required` list is left
 * out, because OpenAPI 3.0 does not allow it.
 */
internal fun SchemaModel.toJson(
    refName: (String) -> String,
    form: SchemaForm,
    defaults: Map<String, JsonElement> = emptyMap(),
): JsonObject =
    when (this) {
        is SchemaModel.Primitive -> {
            buildJsonObject {
                put("type", type)
                format?.let { put("format", it) }
                fixedLength?.let {
                    put("minLength", it)
                    put("maxLength", it)
                }
                minimum?.let { put("minimum", it) }
            }
        }

        is SchemaModel.Alias -> {
            use.toJson(refName, form)
        }

        is SchemaModel.Override -> {
            Json.parseToJsonElement(json).jsonObject
        }

        is SchemaModel.Enum -> {
            buildJsonObject {
                put("type", "string")
                put("enum", JsonArray(values.map(::JsonPrimitive)))
            }
        }

        is SchemaModel.Array -> {
            buildJsonObject {
                put("type", "array")
                put("items", items.toJson(refName, form))
            }
        }

        is SchemaModel.Dictionary -> {
            buildJsonObject {
                put("type", "object")
                put("additionalProperties", values.toJson(refName, form))
            }
        }

        SchemaModel.Unknown -> {
            JsonObject(emptyMap())
        }

        is SchemaModel.Ref -> {
            schemaRef(refName(name))
        }

        is SchemaModel.OneOf -> {
            buildJsonObject {
                put("oneOf", JsonArray(mapping.values.map { schemaRef(refName(it)) }))
                putJsonObject("discriminator") {
                    put("propertyName", discriminator)
                    putJsonObject("mapping") {
                        mapping.forEach { (value, name) -> put(value, SCHEMA_REF_PREFIX + refName(name)) }
                    }
                }
            }
        }

        is SchemaModel.Variant -> {
            val tag = SchemaModel.Property(SchemaModel.Enum(listOf(serialName)))
            val tagged = SchemaModel.Object(mapOf(discriminator to tag), listOf(discriminator))
            buildJsonObject { put("allOf", JsonArray(listOf(schemaRef(refName(ref)), tagged.toJson(refName, form)))) }
        }

        is SchemaModel.Object -> {
            buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    JsonObject(
                        properties.mapValuesTo(LinkedHashMap()) { (name, property) ->
                            property.toJson(refName, form, defaults[name])
                        },
                    ),
                )
                if (required.isNotEmpty()) {
                    put("required", JsonArray(required.map(::JsonPrimitive)))
                }
            }
        }
    }

private fun SchemaModel.Property.toJson(
    refName: (String) -> String,
    form: SchemaForm,
    default: JsonElement? = null,
): JsonObject {
    val plain = schema.toJson(refName, form)
    val typed = if (nullable && schema != SchemaModel.Unknown) plain.orNull(form) else plain
    if (default == null) return typed
    // OpenAPI 3.0 ignores the siblings of a $ref.
    val wrap = schema is SchemaModel.Ref && !nullable && form == SchemaForm.NULLABLE_KEYWORD
    val base = if (wrap) JsonObject(mapOf("allOf" to JsonArray(listOf(typed)))) else typed
    return JsonObject(base + ("default" to default))
}

/** This schema, which has a `type` or is a `$ref`, also allowing `null`. */
private fun JsonObject.orNull(form: SchemaForm): JsonObject {
    val type = this["type"] ?: return JsonObject(mapOf("anyOf" to JsonArray(listOf(this, nullSchema(form)))))
    val result = LinkedHashMap<String, JsonElement>(this)
    (result["enum"] as? JsonArray)?.let { result["enum"] = JsonArray(it + JsonNull) }
    when (form) {
        SchemaForm.NULLABLE_KEYWORD -> result["nullable"] = JsonPrimitive(true)
        SchemaForm.TYPE_UNION -> result["type"] = JsonArray(listOf(type, JsonPrimitive("null")))
    }
    return JsonObject(result)
}

// OpenAPI 3.0 has no null type, and applies `nullable` only next to a `type`.
private fun nullSchema(form: SchemaForm): JsonObject =
    buildJsonObject {
        when (form) {
            SchemaForm.NULLABLE_KEYWORD -> {
                put("type", "object")
                put("nullable", true)
                put("enum", JsonArray(listOf(JsonNull)))
            }

            SchemaForm.TYPE_UNION -> {
                put("type", "null")
            }
        }
    }
