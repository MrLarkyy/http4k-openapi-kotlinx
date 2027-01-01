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
    /** Whether this schema, as far as it is known without its references, accepts null while something restricts it. */
    val nullable: Boolean = false,
    val ref: String? = null,
    /** Accepted types without `null`; `null` when any type is accepted. */
    val types: Set<String>? = null,
    val format: String? = null,
    /** The values of an `enum` or `const` other than null as JSON text, which is the same for equal values. */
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
    val written: WrittenSchema = WrittenSchema(),
    /**
     * Keywords that [over] could not join, with what both sides say. Such a schema equals only one that conflicts in the
     * same way.
     */
    val conflicts: Map<String, List<Any?>> = emptyMap(),
) {
    /** Whether null is decided by this schema, rather than accepted only because nothing restricts it. */
    private val restrictsNull: Boolean
        get() = ref != null || types != null || values != null || oneOf != null || anyOf != null

    /** Whether a `oneOf` or `anyOf` with this branch accepts null, as far as it is known without its references. */
    private val acceptsNull: Boolean get() = nullable || (!never && !restrictsNull)

    /**
     * Whether the comparison knows what every keyword does. One that is not understood can say something about the rest of
     * the schema or about what is below it, unless it is known to stand for itself.
     */
    val isModelled: Boolean get() = other.keys.all { it in INDEPENDENT }

    /**
     * Whether leaving this schema out loses nothing. One that accepts everything and says so of its `additionalProperties`
     * is kept, because a property that it names later was a matter of those.
     */
    val saysNothing: Boolean get() = this == ANY && !written.anyProperties

    /**
     * This schema as an `allOf` when [other] has one to compare with its members: the one that it was written as, or one
     * of itself when it is a member that [other], which consists of nothing else, has too.
     */
    fun alongside(other: SchemaShape): SchemaShape =
        when {
            allOf.isNotEmpty() || other.allOf.isEmpty() -> this
            written.onlyMemberOf != null -> written.onlyMemberOf
            other.copy(allOf = emptyList()) == ANY && this in other.allOf -> asOnlyMember()
            else -> this
        }

    private fun asOnlyMember(): SchemaShape = SchemaShape(allOf = listOf(this), written = WrittenSchema(isOnlyMember = true))

    /** Whether this is a `$ref` with nothing beside it that says more than whether null is accepted. */
    val isBareReference: Boolean
        get() = ref != null && copy(ref = null, nullable = false).saysNothing && !written.anyItems

    /**
     * Whether this schema has the [keyword]. The values of a `const` are those of an `enum`, and an exclusive bound is a
     * `minimum` or a `maximum`.
     */
    fun says(keyword: String): Boolean =
        keyword in other || keyword in counts ||
            when (keyword) {
                "type" -> types != null
                "format" -> format != null
                "enum" -> values != null
                "minimum" -> lower != null
                "maximum" -> upper != null
                "properties" -> properties.isNotEmpty()
                "required" -> required.isNotEmpty()
                "items" -> items != null || written.anyItems
                "additionalProperties" -> additionalProperties != null || written.anyProperties
                "oneOf" -> oneOf != null
                "anyOf" -> anyOf != null
                "allOf" -> allOf.isNotEmpty()
                "discriminator" -> discriminator != null
                else -> false
            }

    /**
     * This schema, whose keywords stand next to a `$ref`, joined with the [target] of that [reference]. Both apply, so a
     * keyword that both sides set differently is not reduced to one of them but listed in [conflicts]. Whether the result
     * accepts null is not set, because it depends on every reference on the way, see [NullAcceptance].
     */
    fun over(
        target: SchemaShape,
        reference: String,
    ): SchemaShape {
        val found = LinkedHashMap<String, List<Any?>>()

        fun conflict(
            keyword: String,
            values: List<Any?>,
        ) {
            found[keyword] = found[keyword].orEmpty() + values
        }

        fun <T : Any> either(
            keyword: String,
            own: T?,
            theirs: T?,
        ): T? {
            if (own != null && theirs != null && own != theirs) conflict(keyword, listOf(own, theirs))
            return own ?: theirs
        }

        fun <T : Any> union(
            own: Map<String, T>,
            theirs: Map<String, T>,
            keyword: (String) -> String,
        ): Map<String, T> {
            for ((name, value) in own) either(keyword(name), value, theirs[name])
            return theirs + own
        }

        for ((keyword, values) in target.conflicts) conflict(keyword, values)
        for ((keyword, values) in conflicts) conflict(keyword, values)
        // `additionalProperties` applies to the properties that its own schema object does not name.
        if ((additionalProperties != null && target.properties.isNotEmpty()) ||
            (target.additionalProperties != null && properties.isNotEmpty())
        ) {
            conflict(
                "additionalProperties",
                listOf(additionalProperties, target.additionalProperties, properties, target.properties),
            )
        }
        // Beside nothing the target is all there is, so what it says is where it says it.
        val places =
            if (isBareReference) {
                target.written.within(written.way)
            } else {
                val parts = written.parts.ifEmpty { listOf(WrittenSchema.Part(this, null)) }
                WrittenSchema(way = written.way, parts = parts + WrittenSchema.Part(target, reference))
            }
        return SchemaShape(
            never = never || target.never,
            ref = target.ref,
            types = either("type", types, target.types),
            format = either("format", format, target.format),
            values = either("enum", values, target.values),
            lower = either("minimum", lower, target.lower),
            upper = either("maximum", upper, target.upper),
            counts = union(counts, target.counts) { it },
            properties = union(properties, target.properties) { "properties" },
            required = target.required + required,
            items = either("items", items, target.items),
            additionalProperties = either("additionalProperties", additionalProperties, target.additionalProperties),
            oneOf = either("oneOf", oneOf, target.oneOf),
            anyOf = either("anyOf", anyOf, target.anyOf),
            allOf = target.allOf + allOf,
            discriminator = either("discriminator", discriminator, target.discriminator),
            other = union(other, target.other) { it },
            written =
                WrittenSchema(
                    unlistedNull = written.unlistedNull || target.written.unlistedNull,
                    anyItems = written.anyItems || target.written.anyItems,
                    anyProperties = written.anyProperties || target.written.anyProperties,
                    way = places.way,
                    oneOfAt = places.oneOfAt,
                    anyOfAt = places.anyOfAt,
                    isConstant = places.isConstant,
                    typeAs = places.typeAs,
                    isNoSchema = places.isNoSchema,
                    parts = places.parts,
                ),
            conflicts = found,
        )
    }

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
        private val NULL_ONLY =
            SchemaShape(nullable = true, types = emptySet(), written = WrittenSchema(valueNull = true))

        private val COUNTS =
            setOf("minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties")

        /** Keywords that, where they are only compared by equality, say nothing about any other keyword or schema. */
        val INDEPENDENT: Set<String> =
            COUNTS +
                setOf(
                    "minimum",
                    "maximum",
                    "exclusiveMinimum",
                    "exclusiveMaximum",
                    "format",
                    "pattern",
                    "multipleOf",
                    "uniqueItems",
                    "readOnly",
                    "writeOnly",
                    "nullable",
                    "contentEncoding",
                    "contentMediaType",
                    "xml",
                    "\$id",
                    "\$schema",
                    "\$defs",
                    "definitions",
                    "\$dynamicAnchor",
                )

        /**
         * Keywords that say nothing about a value; `$anchor` only names a schema for a `$ref`. `$dynamicAnchor` is not
         * one of them, as it also changes what a `$dynamicRef` means.
         */
        val ANNOTATIONS: Set<String> = ComparedPart.SCHEMA.meaningless + setOf("\$comment", "\$anchor")

        fun of(
            schema: JsonElement?,
            dialect: SchemaDialect,
        ): SchemaShape =
            when {
                schema == null -> ANY
                schema is JsonObject -> ofObject(schema, dialect)
                schema is JsonPrimitive && !schema.isString && schema.content == "true" -> ANY
                schema is JsonPrimitive && !schema.isString && schema.content == "false" -> SchemaShape(never = true)
                else -> SchemaShape(other = mapOf("schema" to schema), written = WrittenSchema(isNoSchema = true))
            }

        private fun ofObject(
            schema: JsonObject,
            dialect: SchemaDialect,
        ): SchemaShape {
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

            // OpenAPI 3.0 ignores what stands next to a `$ref`, so a change of it is only known to be some change.
            val ignoresSiblings = dialect == SchemaDialect.OPENAPI_30 && schema["\$ref"]?.let(::string) != null
            for ((keyword, value) in schema) {
                if (ignoresSiblings && keyword != "\$ref") {
                    if (!isAnnotation(keyword)) other[keyword] = value
                    continue
                }
                val understood =
                    when (keyword) {
                        "\$ref" -> {
                            string(value)?.also { ref = it } != null
                        }

                        "type" -> {
                            typeNames(value)?.also { types = it } != null
                        }

                        "nullable" -> {
                            val flag = boolean(value)
                            if (flag == true && dialect == SchemaDialect.OPENAPI_30) nullable = true
                            flag == false || nullable
                        }

                        "format" -> {
                            string(value)?.also { format = it } != null
                        }

                        "enum" -> {
                            (value as? JsonArray)?.also { values = it.mapTo(LinkedHashSet(), ::text) } != null
                        }

                        "const" -> {
                            true.also { constant = text(value) }
                        }

                        "required" -> {
                            strings(value)?.also { required = it } != null
                        }

                        "properties" -> {
                            shapes(value, dialect)?.also { properties = it } != null
                        }

                        "items" -> {
                            (value !is JsonArray).also { if (it) items = of(value, dialect) }
                        }

                        "additionalProperties" -> {
                            true.also { additionalProperties = of(value, dialect) }
                        }

                        "oneOf" -> {
                            branches(value, dialect)?.also { oneOf = it } != null
                        }

                        "anyOf" -> {
                            branches(value, dialect)?.also { anyOf = it } != null
                        }

                        "allOf" -> {
                            branches(value, dialect)?.also { allOf = it } != null
                        }

                        "discriminator" -> {
                            (value as? JsonObject)?.also { discriminator = it } != null
                        }

                        "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum" -> {
                            true.also { bounds[keyword] = value }
                        }

                        in COUNTS -> {
                            number(value)?.also { counts[keyword] = it } != null
                        }

                        else -> {
                            isAnnotation(keyword)
                        }
                    }
                if (!understood) other[keyword] = value
            }
            // A minimum of zero accepts the same as no minimum.
            counts.entries.removeIf { it.key.startsWith("min") && it.value.signum() == 0 }
            val lower = bound(bounds, "minimum", "exclusiveMinimum", 1, dialect, other)
            val upper = bound(bounds, "maximum", "exclusiveMaximum", -1, dialect, other)
            val isConstant = constant != null && values == null
            // `const` accepts what an `enum` of that one value does, and next to an `enum` only what both accept.
            constant?.let { only -> values = values?.intersect(setOf(only)) ?: setOf(only) }
            val unlistedNull = nullable && values?.contains(NULL) == false

            val typeNull = types?.contains("null") == true
            if (typeNull) types = types.orEmpty() - "null"
            val unions = listOfNotNull(oneOf, anyOf)
            // Null is accepted when every keyword that restricts it accepts it; `nullable` of 3.0 overrides them.
            val valueNull =
                if (types == null && values == null) null else (types == null || typeNull) && values?.contains(NULL) != false
            val restricted = valueNull != null || unions.isNotEmpty()
            val allAccept = valueNull != false && unions.all { union -> union.any { it.acceptsNull } }
            val accepted = nullable || (restricted && allAccept)
            // Only null: `type: null` in 3.1, and in 3.0 a nullable type whose `enum` lists nothing but null.
            val nullOnly = values == setOf(NULL) && (accepted || types == null)
            // Whether null is among the values is known from `nullable` and [written], so the enum does not repeat it.
            values = values?.minus(NULL)
            val oneOfNulls = oneOf?.count { it == NULL_ONLY } ?: 0
            val anyOfNull = anyOf?.contains(NULL_ONLY) == true
            val oneOfAt = oneOf.orEmpty().indices.filter { oneOf?.get(it) != NULL_ONLY }
            val anyOfAt = anyOf.orEmpty().indices.filter { anyOf?.get(it) != NULL_ONLY }
            oneOf = oneOf?.slice(oneOfAt)
            anyOf = anyOf?.slice(anyOfAt)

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
                    items = items.takeUnless { it?.saysNothing == true },
                    additionalProperties = additionalProperties.takeUnless { it?.saysNothing == true },
                    oneOf = oneOf,
                    anyOf = anyOf,
                    allOf = allOf,
                    discriminator = discriminator,
                    other = other,
                    written =
                        WrittenSchema(
                            unlistedNull = unlistedNull,
                            orNull = nullable,
                            valueNull = valueNull,
                            oneOfNulls = oneOfNulls,
                            anyOfNull = anyOfNull,
                            anyItems = items?.saysNothing == true,
                            anyProperties = additionalProperties?.saysNothing == true,
                            oneOfAt = oneOfAt,
                            anyOfAt = anyOfAt,
                            isConstant = isConstant,
                        ),
                )
            if (nullOnly && shape.copy(types = null, values = null) == ANY) {
                val typeAs =
                    when {
                        types != null -> "type"
                        isConstant -> "const"
                        else -> "enum"
                    }
                return NULL_ONLY.copy(written = NULL_ONLY.written.copy(typeAs = typeAs))
            }
            return unwrapped(shape, accepted)
        }

        /** A `oneOf`, `anyOf` or `allOf` of one schema, with nothing next to it, means that schema. */
        private fun unwrapped(
            shape: SchemaShape,
            accepted: Boolean,
        ): SchemaShape {
            // Two branches for null reject it whatever the other branch says.
            val keyword =
                when {
                    shape.written.oneOfNulls > 1 -> null
                    shape.oneOf != null && shape.copy(oneOf = null) == ANY -> "oneOf"
                    shape.anyOf != null && shape.copy(anyOf = null) == ANY -> "anyOf"
                    shape.copy(allOf = emptyList()) == ANY -> "allOf"
                    else -> null
                }
            val single =
                when (keyword) {
                    "oneOf" -> shape.oneOf
                    "anyOf" -> shape.anyOf
                    "allOf" -> shape.allOf
                    else -> null
                }?.singleOrNull()
            val result = single ?: shape
            // The one schema of a union that has a branch for null as well means "this or null".
            val written =
                single
                    ?.written
                    ?.besideNull(
                        orNull = shape.written.orNull || shape.written.anyOfNull,
                        eitherNull = shape.written.oneOfNulls == 1 && !shape.written.orNull,
                    )?.let {
                        it.copy(
                            anyProperties = it.anyProperties || shape.written.anyProperties,
                            onlyMemberOf = shape.takeIf { shape.allOf.isNotEmpty() },
                            way = SchemaPlace("", shape).branch(keyword.orEmpty(), 0) + it.way,
                        )
                    }
                    ?: shape.written
            return result.copy(nullable = (accepted || result.nullable) && result.restrictsNull, written = written)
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

        /** Whether the [keyword] restricts no value. */
        fun isAnnotation(keyword: String): Boolean = keyword in ANNOTATIONS || keyword.startsWith("x-")

        private fun branches(
            value: JsonElement,
            dialect: SchemaDialect,
        ): List<SchemaShape>? = (value as? JsonArray)?.map { of(it, dialect) }

        private fun shapes(
            value: JsonElement,
            dialect: SchemaDialect,
        ): Map<String, SchemaShape>? = (value as? JsonObject)?.mapValues { of(it.value, dialect) }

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
            dialect: SchemaDialect,
            other: MutableMap<String, JsonElement>,
        ): Bound? {
            val inclusive = bounds[inclusiveKeyword]
            val exclusive = bounds[exclusiveKeyword]
            val value = inclusive?.let(::number)
            if (inclusive != null && value == null) other[inclusiveKeyword] = inclusive
            // OpenAPI 3.0 marks the `minimum` or `maximum` as exclusive with a boolean, 3.1 writes a number.
            val flag = exclusive?.let(::boolean)
            if (dialect == SchemaDialect.OPENAPI_30) {
                if (flag == null && exclusive != null) other[exclusiveKeyword] = exclusive
                return value?.let { Bound(it, flag == true) }
            }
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
