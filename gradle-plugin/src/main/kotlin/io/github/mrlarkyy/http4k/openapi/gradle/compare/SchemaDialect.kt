package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How the schemas of a document are read; some keywords mean something in OpenAPI 3.0 only, or from 3.1 only. */
internal enum class SchemaDialect {
    OPENAPI_30,

    /** OpenAPI 3.1 and newer. */
    OPENAPI_31,
    ;

    internal companion object {
        fun of(document: JsonObject): SchemaDialect {
            val version = (document["openapi"] as? JsonPrimitive)?.content.orEmpty()
            return if (version.startsWith("3.0.")) OPENAPI_30 else OPENAPI_31
        }
    }
}
