package io.github.mrlarkyy.http4k.openapi.tests.golden

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import com.networknt.schema.dialect.Dialects
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Checks a body against a schema of a rendered document, in the dialect of its OpenAPI version. */
object BodyValidation {
    /**
     * The errors of [body] against [schema], a schema object in JSON whose `$ref`s point into the `components` of
     * [document]. The OpenAPI 3.0 dialect applies `nullable`.
     */
    fun errors(
        spec: OpenApiSpec,
        document: String,
        schema: String,
        body: String,
    ): List<String> {
        val components = Json.parseToJsonElement(document).jsonObject.getValue("components")
        val root = JsonObject(Json.parseToJsonElement(schema).jsonObject + ("components" to components))
        val registry =
            when (spec) {
                OpenApiSpec.V3_0 -> SchemaRegistry.withDialect(Dialects.getOpenApi30())
                OpenApiSpec.V3_1, OpenApiSpec.V3_2 -> SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
            }
        return registry
            .getSchema(root.toString(), InputFormat.JSON)
            .validate(body, InputFormat.JSON)
            .map { "${it.instanceLocation}: ${it.message}" }
    }

    /** The schema object that refers to the component [name]. */
    fun component(name: String): String = """{"${'$'}ref":"#/components/schemas/$name"}"""
}
