package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.http4k.contract.RouteMetaDsl
import org.http4k.contract.bindCallback
import org.http4k.contract.bindWebhook
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.webhook
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.KotlinxSerialization
import org.http4k.lens.BiDiBodyLens
import org.http4k.lens.FormField
import org.http4k.lens.MultipartForm
import org.http4k.lens.MultipartFormField
import org.http4k.lens.MultipartFormFile
import org.http4k.lens.Validator
import org.http4k.lens.WebForm
import org.http4k.lens.contentType
import org.http4k.lens.int
import org.http4k.lens.webForm
import kotlin.test.Test
import kotlin.test.assertEquals

/** http4k leaves forms out of the union that it writes for several examples of one body. */
class SeveralFormExamplesTest {
    private val name = FormField.required("name", "Full name")
    private val age = FormField.int().optional("age")
    private val labels = FormField.multi.required("tags")
    private val webForm = Body.webForm(Validator.Strict, name, age, labels).toLens()

    private val title = MultipartFormField.string().required("title")
    private val file = MultipartFormFile.required("file")

    // Body.multipartForm has another binary signature in newer versions of http4k.
    private val multipart =
        BiDiBodyLens<MultipartForm>(
            listOf(title.meta, file.meta),
            ContentType.MULTIPART_FORM_DATA,
            { MultipartForm() },
            { _, message -> message.contentType(ContentType.MULTIPART_FORM_DATA) },
        )

    @Test
    fun `several examples of a web form give the schema of its fields`() {
        val schema =
            """{"type":"object","properties":{"name":{"type":"string","description":"Full name"},""" +
                """"age":{"type":"integer"},"tags":{"type":"array","items":{"type":"string"}}},"required":["name","tags"]}"""

        assertEquals(everywhere(ContentType.APPLICATION_FORM_URLENCODED, schema), requestBodies { webForms("a", "b") })
    }

    @Test
    fun `several examples of a web form give the body of one example`() {
        assertEquals(requestBodies { webForms("a") }, requestBodies { webForms("a", "b") })
    }

    @Test
    fun `several examples of a multipart form give the body of one example`() {
        val one = requestBodies { multipartForms("a") }
        val schema =
            """{"type":"object","properties":{"title":{"type":"string"},"file":{"type":"string","format":"binary"}},""" +
                """"required":["title","file"]}"""

        assertEquals(everywhere(ContentType.MULTIPART_FORM_DATA, schema), one)
        assertEquals(one, requestBodies { multipartForms("a", "b") })
    }

    @Test
    fun `several examples of a form without required fields give the body of one example`() {
        val optional = Body.webForm(Validator.Strict, age).toLens()

        fun bodies(vararg ages: Int) = requestBodies { ages.forEach { receiving(optional to WebForm().with(age of it)) } }

        assertEquals(bodies(1), bodies(1, 2))
    }

    private fun RouteMetaDsl.webForms(vararg names: String) =
        names.forEach { receiving(webForm to WebForm().with(name of it, labels of listOf("x"))) }

    private fun RouteMetaDsl.multipartForms(vararg titles: String) =
        titles.forEach { receiving(multipart to MultipartForm().with(title of it)) }

    /** The request body of [meta] in a route, in its callback and in a webhook. */
    private fun requestBodies(meta: RouteMetaDsl.() -> Unit): Map<String, JsonElement> {
        val handler =
            contract {
                renderer =
                    OpenApi3(
                        TestApiInfo.create("forms", "v1"),
                        KotlinxSerialization,
                        apiRenderer = KotlinxApiRenderer(),
                        version = OpenApiVersion._3_1_0,
                    )
                descriptionPath = "/openapi.json"
                routes +=
                    "/a" meta {
                        meta()
                        callback("done") { "{\$request.query.url}" meta { meta() } bindCallback POST }
                    } bindContract POST to { _: Request -> Response(OK) }
                webhook("sent") { "/sent" meta { meta() } bindWebhook POST }
            }
        val document = Json.parseToJsonElement(handler(Request(GET, "/openapi.json")).bodyString())
        val route = document.at("paths", "/a", "post")
        return mapOf(
            "route" to route.at("requestBody"),
            "callback" to route.at("callbacks", "done", "/{\$request.query.url}", "post", "requestBody"),
            "webhook" to document.at("webhooks", "sent", "post", "requestBody"),
        )
    }

    private fun everywhere(
        type: ContentType,
        schema: String,
    ): Map<String, JsonElement> =
        listOf("route", "callback", "webhook").associateWith {
            Json.parseToJsonElement("""{"content":{"${type.value}":{"schema":$schema}},"required":true}""")
        }

    private fun JsonElement.at(vararg path: String): JsonElement = path.fold(this) { node, key -> node.jsonObject.getValue(key) }
}
