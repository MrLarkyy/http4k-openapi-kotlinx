package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaFactory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.http4k.contract.RouteMetaDsl
import org.http4k.contract.bindCallback
import org.http4k.contract.bindWebhook
import org.http4k.contract.contract
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiRenderer
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.Api
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.webhook
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.lens.string
import kotlin.test.Test
import kotlin.test.assertEquals

/** An [ApiRenderer] around [KotlinxApiRenderer] may give a type a `oneOf` of its own, which is no union of examples. */
class OwnUnionSchemaTest {
    @Serializable
    data class Choice(
        val value: String,
    )

    @Serializable
    data class Twin(
        val value: String,
    )

    @Serializable
    data class Blank(
        val value: String,
    )

    data class Note(
        val text: String,
    )

    @Serializable
    @SerialName("Entry")
    data class Entry(
        val id: String,
    )

    private val choice = Body.auto<Choice>().toLens()
    private val twin = Body.auto<Twin>().toLens()
    private val blank = Body.auto<Blank>().toLens()
    private val entry = Body.auto<Entry>().toLens()
    private val note = Body.string(ContentType.TEXT_PLAIN).map(::Note, Note::text).toLens()

    @Test
    fun `a oneOf that a renderer gives the only example of a body is kept`() {
        val schemas =
            bodySchemas {
                receiving(choice to Choice("a"))
                returning(OK, choice to Choice("a"))
            }

        assertEquals(everywhere(DISTINCT), schemas)
    }

    @Test
    fun `a oneOf with equal branches that a renderer gives the only example of a body is kept`() {
        val schemas =
            bodySchemas {
                receiving(twin to Twin("a"))
                returning(OK, twin to Twin("a"))
            }

        assertEquals(everywhere(EQUAL), schemas)
    }

    @Test
    fun `a oneOf that a renderer gives a body whose example is no JSON is kept`() {
        val schemas =
            bodySchemas {
                receiving(note to Note("a b"))
                returning(OK, note to Note("a b"))
            }

        assertEquals(everywhere(DISTINCT), schemas)
    }

    @Test
    fun `examples of which one has a oneOf of its own become an anyOf that holds it`() {
        val schemas =
            bodySchemas {
                receiving(choice to Choice("a"))
                receiving(entry to Entry("1"))
                returning(OK, choice to Choice("a"))
                returning(OK, entry to Entry("1"))
            }

        assertEquals(everywhere("""{"anyOf":[$DISTINCT,{"${'$'}ref":"#/components/schemas/Entry"}]}"""), schemas)
    }

    @Test
    fun `several examples of one type with a oneOf of its own become that oneOf`() {
        val schemas =
            bodySchemas {
                receiving(twin to Twin("a"))
                receiving(twin to Twin("b"))
                returning(OK, twin to Twin("a"))
                returning(OK, twin to Twin("b"))
            }

        assertEquals(everywhere(EQUAL), schemas)
    }

    @Test
    fun `an empty oneOf that a renderer gives a type is kept for one and for several examples`() {
        fun schemas(vararg values: String) =
            bodySchemas {
                values.forEach {
                    receiving(blank to Blank(it))
                    returning(OK, blank to Blank(it))
                }
            }

        assertEquals(everywhere(EMPTY), schemas("a"))
        assertEquals(everywhere(EMPTY), schemas("a", "b"))
    }

    /** The request and response schema of [bodies] in a route, in its callback and in a webhook. */
    private fun bodySchemas(bodies: RouteMetaDsl.() -> Unit): Map<String, JsonElement> {
        val handler =
            contract {
                renderer =
                    OpenApi3(
                        TestApiInfo.create("unions", "v1"),
                        KotlinxSerialization,
                        apiRenderer = OwnSchemas(KotlinxApiRenderer()),
                        version = OpenApiVersion._3_1_0,
                    )
                descriptionPath = "/openapi.json"
                routes +=
                    "/a" meta {
                        bodies()
                        callback("done") { "{\$request.query.url}" meta { bodies() } bindCallback POST }
                    } bindContract POST to { _: Request -> Response(OK) }
                webhook("sent") { "/sent" meta { bodies() } bindWebhook POST }
            }
        val document = Json.parseToJsonElement(handler(Request(GET, "/openapi.json")).bodyString())
        val route = document.at("paths", "/a", "post")
        return mapOf(
            "route" to route,
            "callback" to route.at("callbacks", "done", "/{\$request.query.url}", "post"),
            "webhook" to document.at("webhooks", "sent", "post"),
        ).flatMap { (place, operation) ->
            listOf(
                "$place request" to schema(operation.at("requestBody")),
                "$place response" to schema(operation.at("responses", "200")),
            )
        }.toMap()
    }

    private fun everywhere(schema: String): Map<String, JsonElement> =
        listOf("route", "callback", "webhook")
            .flatMap { listOf("$it request", "$it response") }
            .associateWith { Json.parseToJsonElement(schema) }

    private fun schema(body: JsonElement): JsonElement =
        body
            .at("content")
            .jsonObject.values
            .single()
            .at("schema")

    private fun JsonElement.at(vararg path: String): JsonElement = path.fold(this) { node, key -> node.jsonObject.getValue(key) }

    private class OwnSchemas(
        private val renderer: KotlinxApiRenderer,
    ) : ApiRenderer<Api<JsonElement>, JsonElement> by renderer {
        private val factory = JsonSchemaFactory.resolve()

        override fun toSchema(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> =
            when (obj) {
                is Choice, is Note -> own(DISTINCT)
                is Twin -> own(EQUAL)
                is Blank -> own(EMPTY)
                else -> renderer.toSchema(obj, overrideDefinitionId, refModelNamePrefix)
            }

        private fun own(schema: String): JsonSchema<JsonElement> = factory.create(Json.parseToJsonElement(schema), emptyMap())
    }

    private companion object {
        const val DISTINCT = """{"oneOf":[{"type":"string"},{"type":"integer"}]}"""
        const val EQUAL = """{"oneOf":[{"type":"string"},{"type":"string"}]}"""
        const val EMPTY = """{"oneOf":[]}"""
    }
}
