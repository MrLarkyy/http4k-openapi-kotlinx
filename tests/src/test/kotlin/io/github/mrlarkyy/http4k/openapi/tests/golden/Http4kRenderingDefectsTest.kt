package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.http4k.contract.ContractRoute
import org.http4k.contract.RouteMetaDsl
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import org.opentest4j.AssertionFailedError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Pins the http4k rendering defects listed under "Golden files" in `CONTRIBUTING.md`. A test fails when the running
 * http4k version no longer matches what is listed; a version that no table here names fails too.
 */
class Http4kRenderingDefectsTest {
    @Serializable
    data class Shelf(
        val items: List<String>,
    )

    @Serializable
    data class Entry(
        val id: String,
    )

    private val version: String =
        requireNotNull(System.getProperty("h4oa.http4k.version")) { "System property h4oa.http4k.version is not set" }

    @Test
    fun `object schema of a serializable body has an empty required list in OpenAPI 3_0 on http4k 6_0`() {
        val expectedRequired =
            mapOf(
                "6.0.0.0" to listOf(JsonArray(emptyList()), JsonArray(emptyList())),
                "6.61.0.0" to listOf(null, null),
            ).getValue(version)
        val expectedErrors = mapOf("6.0.0.0" to 2, "6.61.0.0" to 0).getValue(version)

        val document = ContractFixtures.render(OpenApiSpec.V3_0, SerializableContract.serializableRoutes())

        assertEquals(expectedRequired, schemas(document).values.map { it.jsonObject["required"] })
        assertEquals(
            expectedErrors,
            validationErrors(OpenApiSpec.V3_0, document).count {
                it.endsWith("/required: must have at least 1 items but found 0")
            },
        )
        OpenApiValidator.validate(
            OpenApiSpec.V3_1,
            ContractFixtures.render(OpenApiSpec.V3_1, SerializableContract.serializableRoutes()),
        )
        OpenApiValidator.validate(
            OpenApiSpec.V3_0,
            ContractFixtures.render(
                OpenApiSpec.V3_0,
                SerializableContract.serializableRoutes(),
                KotlinxApiRenderer(KotlinxSerialization),
            ),
        )
    }

    @Test
    fun `route without a description renders a null description on http4k 6_0`() {
        val expectedDescription = mapOf("6.0.0.0" to JsonNull, "6.61.0.0" to null).getValue(version)
        val expectedErrors =
            mapOf(
                "6.0.0.0" to listOf("/paths/~1a/post/description: null found, string expected"),
                "6.61.0.0" to emptyList(),
            ).getValue(version)

        val document = ContractFixtures.render(OpenApiSpec.V3_0, listOf(route("/a") { returning(OK) }))

        assertEquals(expectedDescription, operation(document, "/a")["description"])
        assertEquals(expectedErrors, validationErrors(OpenApiSpec.V3_0, document))
    }

    @Test
    fun `route that declares no response renders an empty responses object`() {
        val document =
            ContractFixtures.render(OpenApiSpec.V3_0, listOf(route("/a") { description = "No response declared." }))

        assertEquals(JsonObject(emptyMap()), operation(document, "/a")["responses"])
        assertEquals(
            listOf("/paths/~1a/post/responses: must have at least 1 properties"),
            validationErrors(OpenApiSpec.V3_0, document),
        )
    }

    @Test
    fun `one tag name with two descriptions is listed twice which the schema does not catch`() {
        val routes =
            listOf("/a" to "one", "/b" to "two").map { (path, tagDescription) ->
                route(path) {
                    description = "Tagged."
                    tags += RouteTags.of("t", tagDescription)
                    returning(OK)
                }
            }

        val document = ContractFixtures.render(OpenApiSpec.V3_0, routes)

        val expected =
            buildJsonArray {
                add(tag("t", "one"))
                add(tag("t", "two"))
            }
        assertEquals(expected, parse(document).getValue("tags").jsonArray)
        OpenApiValidator.validate(OpenApiSpec.V3_0, document)
    }

    @Test
    fun `body example holding an empty list cannot be rendered`() {
        val lens = Body.auto<Shelf>().toLens()
        val routes = listOf(route("/a") { receiving(lens to Shelf(emptyList())) })

        val failure = assertFailsWith<Exception> { ContractFixtures.render(OpenApiSpec.V3_0, routes) }

        assertEquals("Cannot use an empty list to generate a schema!", failure.message)
    }

    @Test
    fun `two examples of one type at one status render oneOf branches that no value can match`() {
        val lens = Body.auto<Entry>().toLens()
        val routes =
            listOf(
                route("/a") {
                    returning(OK, lens to Entry("1"))
                    returning(OK, lens to Entry("2"))
                },
            )
        // Neither branch requires or forbids anything the other does not, so a value matches both or neither.
        val emptyRequired = mapOf("6.0.0.0" to """"required":[],""", "6.61.0.0" to "").getValue(version)
        val expected =
            listOf("1", "2").map { example ->
                Json.parseToJsonElement(
                    """{"type":"object",$emptyRequired"properties":{"id":{"type":"string","example":"$example"}}}""",
                )
            }

        val branches =
            OpenApiSpec.entries.map { spec ->
                val document = ContractFixtures.render(spec, routes)
                oneOfReferences(document).map { schema(document, it) }
            }

        assertEquals(listOf(expected, expected), branches)
    }

    @Test
    fun `two examples of one type at one status reference one schema twice with KotlinxApiRenderer`() {
        val lens = Body.auto<Entry>().toLens()
        val routes =
            listOf(
                route("/a") {
                    returning(OK, lens to Entry("1"))
                    returning(OK, lens to Entry("2"))
                },
            )

        val document = ContractFixtures.render(OpenApiSpec.V3_0, routes, KotlinxApiRenderer(KotlinxSerialization))

        // Inherited http4k behaviour: its document assembly joins the examples of one status with oneOf.
        assertEquals(listOf("Entry", "Entry"), oneOfReferences(document))
    }

    @Test
    fun `example of a number property is rendered as a string`() {
        val expected =
            mapOf("6.0.0.0" to JsonPrimitive("1.5"), "6.61.0.0" to JsonPrimitive("1.5")).getValue(version)

        val examples =
            OpenApiSpec.entries.map { spec ->
                val document = ContractFixtures.render(spec, SerializableContract.serializableRoutes())
                schemas(document)
                    .values
                    .firstNotNullOf { it.jsonObject.getValue("properties").jsonObject["price"] }
                    .jsonObject["example"]
            }

        assertEquals(listOf(expected, expected), examples)
    }

    private fun schemas(document: String): JsonObject =
        parse(document)
            .getValue("components")
            .jsonObject
            .getValue("schemas")
            .jsonObject

    private fun schema(
        document: String,
        name: String,
    ): JsonElement = schemas(document).getValue(name)

    private fun oneOfReferences(document: String): List<String> =
        operation(document, "/a")
            .getValue("responses")
            .jsonObject
            .getValue("200")
            .jsonObject
            .getValue("content")
            .jsonObject
            .getValue("application/json")
            .jsonObject
            .getValue("schema")
            .jsonObject
            .getValue("oneOf")
            .jsonArray
            .map {
                it.jsonObject
                    .getValue("\$ref")
                    .jsonPrimitive.content
                    .removePrefix("#/components/schemas/")
            }

    private fun route(
        path: String,
        declare: RouteMetaDsl.() -> Unit,
    ): ContractRoute = path meta declare bindContract POST to { _: Request -> Response(OK) }

    private fun tag(
        name: String,
        description: String,
    ): JsonElement =
        buildJsonObject {
            put("name", name)
            put("description", description)
        }

    private fun parse(document: String): JsonObject = Json.parseToJsonElement(document).jsonObject

    private fun operation(
        document: String,
        path: String,
    ): JsonObject =
        parse(document)
            .getValue("paths")
            .jsonObject
            .getValue(path)
            .jsonObject
            .getValue("post")
            .jsonObject

    private fun validationErrors(
        spec: OpenApiSpec,
        document: String,
    ): List<String> =
        try {
            OpenApiValidator.validate(spec, document)
            emptyList()
        } catch (e: AssertionFailedError) {
            e.message
                .orEmpty()
                .lines()
                .drop(1)
                .map(String::trim)
        }
}
