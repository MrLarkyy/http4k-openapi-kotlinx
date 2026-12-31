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

    @Serializable
    data class Named(
        val name: String,
    )

    @Serializable
    data class Extended(
        val id: String,
        val note: String,
    )

    private companion object {
        const val UNEVALUATED_PATH =
            "/paths: property '/a' is not evaluated and the schema does not allow unevaluated properties"

        /** The versions the pinned defects are checked on: those the running http4k can render. */
        val defectSpecs = OpenApiSpec.supportedBy(MatrixEntry.running())
    }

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
        val nullDescription = "/paths/~1a/post/description: null found, string expected"
        val errorsOnLowest =
            mapOf(
                OpenApiSpec.V3_0 to listOf(nullDescription),
                OpenApiSpec.V3_1 to listOf(UNEVALUATED_PATH, nullDescription),
            )
        val expectedErrors =
            mapOf(
                "6.0.0.0" to defectSpecs.map { errorsOnLowest[it] },
                "6.61.0.0" to defectSpecs.map { emptyList<String>() },
            ).getValue(version)

        val documents = renderAll(listOf(route("/a") { returning(OK) }))

        assertEquals(
            defectSpecs.map { expectedDescription },
            documents.map { (_, document) -> operation(document, "/a")["description"] },
        )
        assertEquals(expectedErrors, documents.map { (spec, document) -> validationErrors(spec, document) })
    }

    @Test
    fun `route that declares no response renders an empty responses object`() {
        val noResponses = "/paths/~1a/post/responses: must have at least 1 properties"

        val documents = renderAll(listOf(route("/a") { description = "No response declared." }))

        val since31 =
            listOf(
                UNEVALUATED_PATH,
                noResponses,
                "/paths/~1a/post/responses: required property 'default' not found",
            )
        val expectedErrors =
            mapOf(OpenApiSpec.V3_0 to listOf(noResponses), OpenApiSpec.V3_1 to since31, OpenApiSpec.V3_2 to since31)

        assertEquals(
            defectSpecs.map { JsonObject(emptyMap()) },
            documents.map { (_, document) -> operation(document, "/a")["responses"] },
        )
        assertEquals(
            defectSpecs.map { expectedErrors.getValue(it) },
            documents.map { (spec, document) -> validationErrors(spec, document) },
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

        val documents = renderAll(routes)

        val expected =
            buildJsonArray {
                add(tag("t", "one"))
                add(tag("t", "two"))
            }
        assertEquals(defectSpecs.map { expected }, documents.map { (_, document) -> parse(document)["tags"] })
        assertEquals(
            defectSpecs.map { emptyList<String>() },
            documents.map { (spec, document) -> validationErrors(spec, document) },
        )
    }

    @Test
    fun `body example holding an empty list cannot be rendered`() {
        val lens = Body.auto<Shelf>().toLens()
        val routes = listOf(route("/a") { receiving(lens to Shelf(emptyList())) })

        val failures =
            defectSpecs.map { spec ->
                assertFailsWith<Exception> { ContractFixtures.render(spec, routes) }.message
            }

        val message = "Cannot use an empty list to generate a schema!"
        assertEquals(defectSpecs.map { message }, failures)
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
        val expected = listOf(stockBranch("id", "1"), stockBranch("id", "2"))

        val branches =
            renderAll(routes).map { (_, document) ->
                responseReferences(document).map { schema(document, it) }
            }

        assertEquals(defectSpecs.map { expected }, branches)
    }

    @Test
    fun `two types at one status render oneOf branches that accept each other's examples`() {
        val entry = Body.auto<Entry>().toLens()
        val named = Body.auto<Named>().toLens()
        val routes =
            listOf(
                route("/a") {
                    returning(OK, entry to Entry("1"))
                    returning(OK, named to Named("n"))
                },
            )
        val expected = listOf(stockBranch("id", "1"), stockBranch("name", "n"))

        val branches =
            renderAll(routes).map { (_, document) ->
                responseReferences(document).map { schema(document, it) }
            }

        assertEquals(defectSpecs.map { expected }, branches)
    }

    @Test
    fun `several request body examples render oneOf branches that accept each other's examples`() {
        val entry = Body.auto<Entry>().toLens()
        val named = Body.auto<Named>().toLens()
        val oneType =
            route("/a") {
                receiving(entry to Entry("1"))
                receiving(entry to Entry("2"))
            }
        val twoTypes =
            route("/a") {
                receiving(entry to Entry("1"))
                receiving(named to Named("n"))
            }
        val expectedOneType = listOf(stockBranch("id", "1"), stockBranch("id", "2"))
        val expectedTwoTypes = listOf(stockBranch("id", "1"), stockBranch("name", "n"))

        val branches =
            listOf(oneType, twoTypes).flatMap { route ->
                renderAll(listOf(route)).map { (_, document) ->
                    requestReferences(document).map { schema(document, it) }
                }
            }

        val expected = listOf(expectedOneType, expectedTwoTypes).flatMap { perSpec -> defectSpecs.map { perSpec } }
        assertEquals(expected, branches)
    }

    @Test
    fun `two examples of one type reference one schema twice with KotlinxApiRenderer`() {
        val lens = Body.auto<Entry>().toLens()
        val routes =
            listOf(
                route("/a") {
                    receiving(lens to Entry("1"))
                    receiving(lens to Entry("2"))
                    returning(OK, lens to Entry("1"))
                    returning(OK, lens to Entry("2"))
                },
            )

        val documents = renderAll(routes, KotlinxApiRenderer(KotlinxSerialization))

        // Inherited http4k behaviour: its document assembly joins the examples of one body with oneOf.
        val twice = listOf("Entry", "Entry")
        assertEquals(
            defectSpecs.flatMap { listOf(twice, twice) },
            documents.flatMap { (_, document) -> listOf(requestReferences(document), responseReferences(document)) },
        )
    }

    @Test
    fun `two types are kept apart by KotlinxApiRenderer only through their required properties`() {
        val entry = Body.auto<Entry>().toLens()
        val named = Body.auto<Named>().toLens()
        val extended = Body.auto<Extended>().toLens()
        val routes =
            listOf(
                route("/a") {
                    // Neither example has what the other type requires.
                    receiving(entry to Entry("1"))
                    receiving(named to Named("n"))
                    // The Extended example has everything Entry requires, so it matches both branches.
                    returning(OK, entry to Entry("1"))
                    returning(OK, extended to Extended("2", "x"))
                },
            )

        val documents = renderAll(routes, KotlinxApiRenderer(KotlinxSerialization))

        val apart = listOf(required("id"), required("name"))
        val overlapping = listOf(required("id"), required("id", "note"))
        assertEquals(
            defectSpecs.flatMap { listOf(apart, overlapping) },
            documents.flatMap { (_, document) ->
                listOf(requestReferences(document), responseReferences(document)).map { references ->
                    references.map { schema(document, it).jsonObject["required"] }
                }
            },
        )
    }

    @Test
    fun `example of a number property is rendered as a string`() {
        val expected =
            mapOf("6.0.0.0" to JsonPrimitive("1.5"), "6.61.0.0" to JsonPrimitive("1.5")).getValue(version)

        val examples =
            defectSpecs.map { spec ->
                val document = ContractFixtures.render(spec, SerializableContract.serializableRoutes())
                schemas(document)
                    .values
                    .firstNotNullOf { it.jsonObject.getValue("properties").jsonObject["price"] }
                    .jsonObject["example"]
            }

        assertEquals(defectSpecs.map { expected }, examples)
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

    /** A schema as http4k builds it for an example with one string property: nothing is required of a value. */
    private fun stockBranch(
        property: String,
        example: String,
    ): JsonElement {
        val emptyRequired = mapOf("6.0.0.0" to """"required":[],""", "6.61.0.0" to "").getValue(version)
        return Json.parseToJsonElement(
            """{"type":"object",$emptyRequired"properties":{"$property":{"type":"string","example":"$example"}}}""",
        )
    }

    private fun required(vararg names: String): JsonElement = JsonArray(names.map { JsonPrimitive(it) })

    private fun renderAll(routes: List<ContractRoute>): List<Pair<OpenApiSpec, String>> =
        defectSpecs.map { it to ContractFixtures.render(it, routes) }

    private fun renderAll(
        routes: List<ContractRoute>,
        renderer: KotlinxApiRenderer,
    ): List<Pair<OpenApiSpec, String>> = defectSpecs.map { it to ContractFixtures.render(it, routes, renderer) }

    private fun requestReferences(document: String): List<String> =
        oneOfReferences(operation(document, "/a").getValue("requestBody").jsonObject)

    private fun responseReferences(document: String): List<String> =
        oneOfReferences(
            operation(document, "/a")
                .getValue("responses")
                .jsonObject
                .getValue("200")
                .jsonObject,
        )

    private fun oneOfReferences(body: JsonObject): List<String> =
        body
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
