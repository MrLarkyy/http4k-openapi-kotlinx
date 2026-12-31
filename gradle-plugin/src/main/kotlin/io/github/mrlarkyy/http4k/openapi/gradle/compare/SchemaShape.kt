package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/**
 * A schema reduced to what it accepts, so that equal meanings written in OpenAPI 3.0 and 3.1 are equal. Annotations are
 * left out. A keyword, or a keyword value, that is not understood is kept as it is in [other].
 */
internal data class SchemaShape(
    /** The `false` schema, which accepts nothing. */
    val never: Boolean = false,
    /** Whether null is accepted besides what [ref], [types], [oneOf] or [anyOf] accept. */
    val nullable: Boolean = false,
    val ref: String? = null,
    /** Accepted types without `null`; `null` when any type is accepted. */
    val types: Set<String>? = null,
    val format: String? = null,
    /** The values of an `enum` or `const` as JSON text, which is the same for equal values. */
    val values: Set<String>? = null,
    val lower: Bound? = null,
    val upper: Bound? = null,
    /** `minLength`, `maxItems` and the like by keyword. */
    val counts: Map<String, BigDecimal> = emptyMap(),
    val properties: Map<String, SchemaShape> = emptyMap(),
    val required: Set<String> = emptySet(),
    val items: SchemaShape? = null,
    val additionalProperties: SchemaShape? = null,
    val oneOf: List<SchemaShape>? = null,
    val anyOf: List<SchemaShape>? = null,
    val allOf: List<SchemaShape> = emptyList(),
    val discriminator: JsonObject? = null,
    val other: Map<String, JsonElement> = emptyMap(),
) {
    /** Whether null is decided by this schema, rather than accepted only because nothing restricts it. */
    val restrictsNull: Boolean get() = ref != null || types != null || oneOf != null || anyOf != null

    /** This schema, whose keywords stand next to a `$ref`, joined with the [target] of that reference. */
    fun over(target: SchemaShape): SchemaShape =
        SchemaShape(
            never = never || target.never,
            nullable = nullable || target.nullable,
            ref = target.ref,
            types = types ?: target.types,
            format = format ?: target.format,
            values = values ?: target.values,
            lower = lower ?: target.lower,
            upper = upper ?: target.upper,
            counts = target.counts + counts,
            properties = target.properties + properties,
            required = target.required + required,
            items = items ?: target.items,
            additionalProperties = additionalProperties ?: target.additionalProperties,
            oneOf = oneOf ?: target.oneOf,
            anyOf = anyOf ?: target.anyOf,
            allOf = target.allOf + allOf,
            discriminator = discriminator ?: target.discriminator,
            other = target.other + other,
        )

    /** A `minimum` or `maximum`; OpenAPI 3.0 and 3.1 write the exclusive ones differently. */
    data class Bound(
        val value: BigDecimal,
        val exclusive: Boolean,
    )

    internal companion object {
        /** Accepts every value: `{}`, `true` or no schema at all. */
        val ANY: SchemaShape = SchemaShape()

        private const val MAX_NUMBER_LENGTH = 1000
        private const val MAX_WRITTEN_ZEROS = 20
        private const val NULL = "null"
        private val NULL_ONLY = SchemaShape(nullable = true, types = emptySet())
        private val COUNTS =
            setOf("minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties")

        // `$anchor` only names a schema for a `$ref`, so it restricts nothing.
        // `$dynamicAnchor` is not listed: it also changes what a `$dynamicRef` means.
        private val ANNOTATIONS =
            setOf("description", "example", "examples", "title", "default", "deprecated", "externalDocs", "xml") +
                setOf("\$comment", "\$anchor")

        fun of(schema: JsonElement?): SchemaShape =
            when {
                schema == null -> ANY
                schema is JsonObject -> ofObject(schema)
                schema is JsonPrimitive && !schema.isString && schema.content == "true" -> ANY
                schema is JsonPrimitive && !schema.isString && schema.content == "false" -> SchemaShape(never = true)
                else -> SchemaShape(other = mapOf("schema" to schema))
            }

        private fun ofObject(schema: JsonObject): SchemaShape {
            var nullable = false
            var ref: String? = null
            var types: Set<String>? = null
            var format: String? = null
            var values: Set<String>? = null
            var constant: String? = null
            var properties = emptyMap<String, SchemaShape>()
            var required = emptySet<String>()
            var items: SchemaShape? = null
            var additionalProperties: SchemaShape? = null
            var oneOf: List<SchemaShape>? = null
            var anyOf: List<SchemaShape>? = null
            var allOf = emptyList<SchemaShape>()
            var discriminator: JsonObject? = null
            val counts = LinkedHashMap<String, BigDecimal>()
            val other = LinkedHashMap<String, JsonElement>()
            val bounds = LinkedHashMap<String, JsonElement>()

            for ((keyword, value) in schema) {
                val understood =
                    when (keyword) {
                        "\$ref" -> string(value)?.also { ref = it } != null
                        "type" -> typeNames(value)?.also { types = it } != null
                        "nullable" -> boolean(value)?.also { if (it) nullable = true } != null
                        "format" -> string(value)?.also { format = it } != null
                        "enum" -> (value as? JsonArray)?.also { values = it.mapTo(LinkedHashSet(), ::text) } != null
                        "const" -> true.also { constant = text(value) }
                        "required" -> strings(value)?.also { required = it } != null
                        "properties" -> shapes(value)?.also { properties = it } != null
                        "items" -> (value !is JsonArray).also { if (it) items = of(value) }
                        "additionalProperties" -> true.also { additionalProperties = of(value) }
                        "oneOf" -> branches(value)?.also { oneOf = it } != null
                        "anyOf" -> branches(value)?.also { anyOf = it } != null
                        "allOf" -> branches(value)?.also { allOf = it } != null
                        "discriminator" -> (value as? JsonObject)?.also { discriminator = it } != null
                        "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum" -> true.also { bounds[keyword] = value }
                        in COUNTS -> number(value)?.also { counts[keyword] = it } != null
                        else -> keyword in ANNOTATIONS || keyword.startsWith("x-")
                    }
                if (!understood) other[keyword] = value
            }
            // A minimum of zero accepts the same as no minimum.
            counts.entries.removeIf { it.key.startsWith("min") && it.value.signum() == 0 }
            val lower = bound(bounds, "minimum", "exclusiveMinimum", 1, other)
            val upper = bound(bounds, "maximum", "exclusiveMaximum", -1, other)
            // `const` accepts what an `enum` of that one value does, and next to an `enum` only what both accept.
            constant?.let { only -> values = values?.intersect(setOf(only)) ?: setOf(only) }

            if (types?.contains("null") == true) {
                nullable = true
                types = types.orEmpty() - "null"
            }
            for (union in listOf(oneOf, anyOf)) {
                if (union != null && NULL_ONLY in union) nullable = true
            }
            oneOf = oneOf?.filter { it != NULL_ONLY }
            anyOf = anyOf?.filter { it != NULL_ONLY }

            val shape =
                SchemaShape(
                    ref = ref,
                    types = types,
                    format = format,
                    values = values,
                    lower = lower,
                    upper = upper,
                    counts = counts,
                    properties = properties,
                    required = required,
                    items = items.takeUnless { it == ANY },
                    additionalProperties = additionalProperties.takeUnless { it == ANY },
                    oneOf = oneOf,
                    anyOf = anyOf,
                    allOf = allOf,
                    discriminator = discriminator,
                    other = other,
                )
            // Only null: `type: null` in 3.1, and in 3.0 a nullable type whose `enum` lists nothing but null.
            val nullOnly = values == setOf(NULL) && (nullable || types == null)
            if (nullOnly && shape.copy(types = null, values = null) == ANY) return NULL_ONLY
            return unwrapped(shape, nullable)
        }

        /** A `oneOf`, `anyOf` or `allOf` of one schema, with nothing next to it, means that schema. */
        private fun unwrapped(
            shape: SchemaShape,
            nullable: Boolean,
        ): SchemaShape {
            val single =
                when {
                    shape.oneOf != null && shape.copy(oneOf = null) == ANY -> shape.oneOf.singleOrNull()
                    shape.anyOf != null && shape.copy(anyOf = null) == ANY -> shape.anyOf.singleOrNull()
                    shape.copy(allOf = emptyList()) == ANY -> shape.allOf.singleOrNull()
                    else -> null
                }
            val result = single ?: shape
            val isNullable = (nullable || result.nullable) && result.restrictsNull
            return result.copy(
                nullable = isNullable,
                values = result.values?.let { if (isNullable) it - NULL else it },
            )
        }

        /** Texts, unlike elements, stay fast to look up when a document holds many with one hash code. */
        private fun text(value: JsonElement): String = ordered(value).toString()

        private fun ordered(value: JsonElement): JsonElement =
            when (value) {
                is JsonObject -> JsonObject(value.toSortedMap().mapValues { ordered(it.value) })
                is JsonArray -> JsonArray(value.map(::ordered))
                else -> number(value)?.let { JsonPrimitive(readable(it)) } ?: value
            }

        /** Writes 100 as `100` instead of `1E+2`, but does not write out the zeros of a huge exponent. */
        private fun readable(number: BigDecimal): BigDecimal = if (number.scale() in -MAX_WRITTEN_ZEROS..-1) number.setScale(0) else number

        private fun branches(value: JsonElement): List<SchemaShape>? = (value as? JsonArray)?.map(::of)

        private fun shapes(value: JsonElement): Map<String, SchemaShape>? = (value as? JsonObject)?.mapValues { of(it.value) }

        private fun string(value: JsonElement): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun boolean(value: JsonElement): Boolean? =
            (value as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()

        private fun number(value: JsonElement): BigDecimal? =
            (value as? JsonPrimitive)
                ?.takeIf { !it.isString && it.content.length <= MAX_NUMBER_LENGTH }
                ?.content
                ?.toBigDecimalOrNull()
                ?.stripTrailingZeros()

        private fun strings(value: JsonElement): Set<String>? {
            val array = value as? JsonArray ?: return null
            val strings = array.mapNotNullTo(LinkedHashSet(), ::string)
            return strings.takeIf { array.all { element -> string(element) != null } }
        }

        private fun typeNames(value: JsonElement): Set<String>? = string(value)?.let(::setOf) ?: strings(value)

        /** The tighter of the inclusive and the exclusive bound; [tighter] is the sign of a tighter value's comparison. */
        private fun bound(
            bounds: Map<String, JsonElement>,
            inclusiveKeyword: String,
            exclusiveKeyword: String,
            tighter: Int,
            other: MutableMap<String, JsonElement>,
        ): Bound? {
            val inclusive = bounds[inclusiveKeyword]
            val exclusive = bounds[exclusiveKeyword]
            val value = inclusive?.let(::number)
            if (inclusive != null && value == null) other[inclusiveKeyword] = inclusive
            // OpenAPI 3.0 marks the `minimum` or `maximum` as exclusive with a boolean.
            val flag = exclusive?.let(::boolean)
            if (flag != null) return value?.let { Bound(it, flag) }
            val limit = exclusive?.let(::number)
            if (exclusive != null && limit == null) other[exclusiveKeyword] = exclusive
            return when {
                limit == null -> value?.let { Bound(it, false) }
                value != null && value.compareTo(limit) * tighter > 0 -> Bound(value, false)
                else -> Bound(limit, true)
            }
        }
    }
}
