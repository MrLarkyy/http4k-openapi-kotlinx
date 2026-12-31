package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonObject

/**
 * Schema of one definition, free of http4k and kotlinx.serialization types and of the OpenAPI version of the document.
 */
internal sealed interface SchemaModel {
    /** The use of a [schema] as a property, list item or map value, which may also be `null` when [nullable]. */
    data class Property(
        val schema: SchemaModel,
        val nullable: Boolean = false,
    )

    /** An object with [properties] in declaration order; every name in [required] is a key of [properties]. */
    data class Object(
        val properties: Map<String, Property> = emptyMap(),
        val required: List<String> = emptyList(),
    ) : SchemaModel

    /**
     * A JSON primitive of the OpenAPI [type] and an optional [format]; a string of [fixedLength] characters, or a number
     * of at least [minimum].
     */
    data class Primitive(
        val type: String,
        val format: String? = null,
        val fixedLength: Int? = null,
        val minimum: Int? = null,
    ) : SchemaModel

    /** The validated [schema] that a user gave for a type, which has a `type`. */
    data class Override(
        val schema: JsonObject,
    ) : SchemaModel {
        // The key order is written to the document, so schemas that differ only in it are not interchangeable.
        override fun equals(other: Any?): Boolean = other is Override && other.schema.toString() == schema.toString()

        override fun hashCode(): Int = schema.toString().hashCode()
    }

    /** A definition that is what [use] is: a value class or an overridden type that is an example of its own. */
    data class Alias(
        val use: Property,
    ) : SchemaModel

    /** A string that is one of [values]. */
    data class Enum(
        val values: List<String>,
    ) : SchemaModel

    /** An array of [items]. */
    data class Array(
        val items: Property,
    ) : SchemaModel

    /** An object with any property names and [values] as their values. */
    data class Dictionary(
        val values: Property,
    ) : SchemaModel

    /** One of several definitions, told apart by the [discriminator] property; [mapping] maps its values to names. */
    data class OneOf(
        val discriminator: String,
        val mapping: Map<String, String>,
    ) : SchemaModel

    /** The definition called [ref] with the [discriminator] property that holds [serialName]. */
    data class Variant(
        val ref: String,
        val discriminator: String,
        val serialName: String,
    ) : SchemaModel

    /** Any JSON value, `null` included. */
    data object Unknown : SchemaModel

    /** A reference to the definition called [name]. */
    data class Ref(
        val name: String,
    ) : SchemaModel
}
