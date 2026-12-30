package io.github.mrlarkyy.http4k.openapi.tests.golden

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class PolymorphicGoldenTest {
    @Test
    fun `polymorphic contract as openapi 3_0`() {
        GoldenOpenApi.verify("polymorphic-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `polymorphic contract as openapi 3_1`() {
        GoldenOpenApi.verify("polymorphic-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `the encoded example is valid against its component`() {
        val components =
            Json.parseToJsonElement(render(OpenApiSpec.V3_1)).jsonObject.getValue("components")
        val schema =
            JsonObject(
                mapOf("\$ref" to JsonPrimitive("#/components/schemas/Drawing"), "components" to components),
            )
        val encoded = PolymorphicContract.format.asFormatString(PolymorphicContract.drawing)

        val errors =
            SchemaRegistry
                .withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(schema.toString(), InputFormat.JSON)
                .validate(encoded, InputFormat.JSON)

        assertEquals(emptyList(), errors.map { "${it.instanceLocation}: ${it.message}" })
    }

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, PolymorphicContract.routes(), KotlinxApiRenderer(PolymorphicContract.format))
}
