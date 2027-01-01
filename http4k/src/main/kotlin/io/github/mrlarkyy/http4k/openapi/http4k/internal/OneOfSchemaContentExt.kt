package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.http4k.contract.openapi.v3.BodyContent

/** The private field of http4k's union that holds the contents of all examples, forms included. */
private const val EXAMPLES_FIELD = "schemas"

private val ANY_OBJECT = JsonObject(mapOf("type" to JsonPrimitive("object")))

/**
 * The schema of a body with several examples, for which http4k wrote [schema]: the one schema that all examples have,
 * or an `anyOf` of the different ones. http4k joins them with `oneOf`, which a value matching two of them fails.
 *
 * http4k leaves forms out of its `oneOf`, so their schemas are read from [examplesField]. If the loaded http4k does not
 * have that field, a union without branches, which only forms give, becomes a schema that accepts any object.
 */
internal fun BodyContent.OneOfSchemaContent<*>.withoutUnion(
    schema: JsonElement,
    examplesField: String = EXAMPLES_FIELD,
): JsonElement {
    val written = (schema as? JsonObject)?.get("oneOf") as? JsonArray ?: return schema
    val forms = examplesOrNull(examplesField)?.filterIsInstance<BodyContent.FormContent>()?.map { it.schema.toJson() }
    val distinct = (written + forms.orEmpty()).distinct()
    return when (distinct.size) {
        0 -> if (forms == null) ANY_OBJECT else schema
        1 -> distinct.single()
        else -> JsonObject(mapOf("anyOf" to JsonArray(distinct)))
    }
}

private fun BodyContent.OneOfSchemaContent<*>.examplesOrNull(field: String): List<*>? =
    try {
        val examples = BodyContent.OneOfSchemaContent::class.java.getDeclaredField(field)
        if (examples.trySetAccessible()) examples.get(this) as? List<*> else null
    } catch (_: NoSuchFieldException) {
        null
    }

/** This schema as http4k writes it for a form with one example. */
private fun BodyContent.FormContent.FormSchema.toJson(): JsonElement {
    // Not null in http4k 6.0.0.0, but null in newer versions when no field is required.
    val names: List<String>? = required
    return JsonObject(
        buildMap {
            put("type", JsonPrimitive("object"))
            put("properties", properties.toJson())
            if (!names.isNullOrEmpty()) put("required", JsonArray(names.map(::JsonPrimitive)))
        },
    )
}

private fun Any?.toJson(): JsonElement =
    if (this is Map<*, *>) {
        JsonObject(entries.associate { (key, value) -> key.toString() to value.toJson() })
    } else {
        JsonPrimitive(toString())
    }
