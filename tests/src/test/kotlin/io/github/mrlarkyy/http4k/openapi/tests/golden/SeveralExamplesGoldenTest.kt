package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.http4k.format.KotlinxSerialization
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test
import kotlin.test.assertEquals

class SeveralExamplesGoldenTest {
    private val paths = listOf("/entries", "/entry-lists", "/overlapping", "/shapes", "/elements")

    @Test
    fun `several examples contract as openapi 3_0`() {
        GoldenOpenApi.verify("several-examples-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `several examples contract as openapi 3_1`() {
        GoldenOpenApi.verify("several-examples-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `every example is valid against the 3_0 schema of its body`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0))
    }

    @Test
    fun `every example is valid against the 3_1 schema of its body`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1))
    }

    @Test
    @EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
    fun `several examples contract as openapi 3_2`() {
        GoldenOpenApi.verify("several-examples-3.2", OpenApiSpec.V3_2, { render(OpenApiSpec.V3_2) })
    }

    @Test
    @EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
    fun `every example is valid against the 3_2 schema of its body`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_2))
    }

    private fun errors(spec: OpenApiSpec): List<String> {
        val document = render(spec)
        val root = Json.parseToJsonElement(document).jsonObject
        return paths.flatMap { path ->
            val operation = root.child("paths").child(path).child("post")
            listOf(operation.child("requestBody"), operation.child("responses").child("200")).flatMap { body ->
                val schema =
                    body
                        .child("content")
                        .child("application/json")
                        .child("schema")
                        .toString()
                SeveralExamplesContract.encoded(path).flatMap { BodyValidation.errors(spec, document, schema, it) }
            }
        }
    }

    private fun JsonObject.child(name: String): JsonObject = getValue(name).jsonObject

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, SeveralExamplesContract.routes(), KotlinxApiRenderer(KotlinxSerialization))
}
