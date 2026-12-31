package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.http4k.format.KotlinxSerialization
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test
import kotlin.test.assertEquals

class ValueClassesGoldenTest {
    @Test
    fun `value classes contract as openapi 3_0`() {
        GoldenOpenApi.verify("value-classes-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `value classes contract as openapi 3_1`() {
        GoldenOpenApi.verify("value-classes-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `bodies with value classes are valid against their 3_0 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0))
    }

    @Test
    fun `bodies with value classes are valid against their 3_1 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1))
    }

    @Test
    @EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
    fun `value classes contract as openapi 3_2`() {
        GoldenOpenApi.verify("value-classes-3.2", OpenApiSpec.V3_2, { render(OpenApiSpec.V3_2) })
    }

    @Test
    @EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
    fun `bodies with value classes are valid against their 3_2 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_2))
    }

    private fun errors(spec: OpenApiSpec): List<String> {
        val document = render(spec)
        val paths = Json.parseToJsonElement(document).jsonObject.child("paths")
        return ValueClassesContract.encoded().flatMap { (path, body) ->
            val schema =
                paths
                    .child(path)
                    .child("post")
                    .child("requestBody")
                    .child("content")
                    .child("application/json")
                    .child("schema")
                    .toString()
            BodyValidation.errors(spec, document, schema, body)
        }
    }

    private fun JsonObject.child(name: String): JsonObject = getValue(name).jsonObject

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, ValueClassesContract.routes(), KotlinxApiRenderer(KotlinxSerialization))
}
