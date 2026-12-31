package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.OverrideSchemaValidator
import kotlinx.serialization.json.JsonObject

/**
 * Schemas and default omissions that replace what the descriptors say. Build one with [Builder].
 *
 * Kotlin: `SchemaOverrides.Builder().type(Money::class.java, buildJsonObject { put("type", "string") }).build()`
 *
 * Java: `new SchemaOverrides.Builder().serialName("com.example.Money", schema).withoutDefaults().build()`
 */
public class SchemaOverrides private constructor(
    internal val types: Map<Class<*>, JsonObject>,
    internal val serialNames: Map<String, JsonObject>,
    internal val omittedDefaults: Map<String, Set<String>>,
    internal val omitsAllDefaults: Boolean,
) {
    /**
     * Collects overrides; not safe for use from several threads at once.
     *
     * A schema is `{}` (any JSON) or has a single string `type` (`string`, `number`, `integer`, `boolean`, `array` with
     * `items`, or `object`), and so has every schema nested in it. The other keywords allowed are `format`, `title`,
     * `description`, `pattern`, `minLength`, `maxLength`, `minimum`, `maximum`, `multipleOf`, `minItems`, `maxItems`,
     * `uniqueItems`, `minProperties`, `maxProperties`, `enum`, `properties`, `required`, `additionalProperties`,
     * `default`, `example`, `deprecated`, `readOnly` and `writeOnly`. Nullability comes from the property that has the
     * type, so there is no `nullable`. A schema is at most 4096 characters of JSON and 16 objects or arrays deep, and
     * one builder takes at most 1024 overrides and omitted defaults.
     *
     * Every method throws [IllegalArgumentException] for a repeated key, a schema outside these rules or an entry
     * too many.
     */
    public class Builder {
        private val types = LinkedHashMap<Class<*>, JsonObject>()
        private val serialNames = LinkedHashMap<String, JsonObject>()
        private val omittedDefaults = LinkedHashMap<String, MutableSet<String>>()
        private var omitsAllDefaults = false
        private var entries = 0

        /**
         * The schema of contextual elements of class [type] and of body examples of it. It also replaces the choice of
         * an open polymorphic base of that class. A primitive class and its boxed class are the same key.
         */
        public fun type(
            type: Class<*>,
            schema: JsonObject,
        ): Builder {
            val boxed = type.kotlin.javaObjectType
            require(boxed !in types) { "There is already a schema override for type ${boxed.name}" }
            val copy = OverrideSchemaValidator.validated("type ${boxed.name}", schema)
            addEntry()
            types[boxed] = copy
            return this
        }

        /** The schema of every descriptor with the serial name [serialName]. */
        public fun serialName(
            serialName: String,
            schema: JsonObject,
        ): Builder {
            require(serialName !in serialNames) { "There is already a schema override for serial name '$serialName'" }
            val copy = OverrideSchemaValidator.validated("serial name '$serialName'", schema)
            addEntry()
            serialNames[serialName] = copy
            return this
        }

        /**
         * Leaves out the `default` of the property [property] of the class with the serial name [serialName], and every
         * `default` that holds a value of that class, also inside a list, a map, a value class or a subclass of a sealed
         * or open hierarchy. A `default` whose contents the descriptors do not tell, such as that of a contextual or
         * overridden type that is no primitive or enum, is left out too. So is one with the same text as the omitted
         * one, or with that text in it when it has at least 4 characters, when an example holds both classes; when the
         * class rejects its objects in that example without the property, the text is not known and every `default` with
         * a text in it is left out. The example of a body is published as given.
         *
         * [serialName] is that of the concrete class; an unknown one, or that of a sealed or open base, has no effect.
         * A class of that serial name without the property fails the rendering. A serializer with another serial name
         * that writes the class itself, as a string, a class or a map, is not recognised: name the property that holds
         * such a value too, or use [withoutDefaults].
         */
        public fun withoutDefault(
            serialName: String,
            property: String,
        ): Builder {
            require(omittedDefaults[serialName]?.contains(property) != true) {
                "The default of property '$property' of '$serialName' is already omitted"
            }
            addEntry()
            omittedDefaults.getOrPut(serialName) { LinkedHashSet() }.add(property)
            return this
        }

        /** Leaves out every `default`. */
        public fun withoutDefaults(): Builder {
            omitsAllDefaults = true
            return this
        }

        /** The overrides added so far; adding more to this builder does not change them. */
        public fun build(): SchemaOverrides =
            SchemaOverrides(
                LinkedHashMap(types),
                LinkedHashMap(serialNames),
                omittedDefaults.mapValues { (_, properties) -> LinkedHashSet(properties) },
                omitsAllDefaults,
            )

        private fun addEntry() {
            require(entries < MAX_ENTRIES) { "A schema override builder takes at most $MAX_ENTRIES entries" }
            entries++
        }

        private companion object {
            const val MAX_ENTRIES = 1024
        }
    }
}
