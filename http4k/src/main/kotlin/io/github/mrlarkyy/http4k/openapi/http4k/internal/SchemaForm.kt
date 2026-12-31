package io.github.mrlarkyy.http4k.openapi.http4k.internal

/** How a document writes a schema that also allows `null`. */
internal enum class SchemaForm {
    /** OpenAPI 3.0: the `nullable` keyword. */
    NULLABLE_KEYWORD,

    /** OpenAPI 3.1 and later: `null` as one of the types. */
    TYPE_UNION,
    ;

    internal companion object {
        /** The form of a document whose `openapi` field is [openapi]. */
        fun of(openapi: String): SchemaForm = if (openapi.startsWith("3.0")) NULLABLE_KEYWORD else TYPE_UNION
    }
}
