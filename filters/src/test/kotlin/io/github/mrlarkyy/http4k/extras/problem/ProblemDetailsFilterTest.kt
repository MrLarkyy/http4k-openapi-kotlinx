package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.lens.ContentNegotiation
import org.http4k.lens.FormField
import org.http4k.lens.Header
import org.http4k.lens.LensFailure
import org.http4k.lens.Missing
import org.http4k.lens.MultipartForm
import org.http4k.lens.MultipartFormField
import org.http4k.lens.Path
import org.http4k.lens.Query
import org.http4k.lens.Validator
import org.http4k.lens.int
import org.http4k.lens.string
import org.http4k.lens.webForm
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame

class ProblemDetailsFilterTest {
    private val bare500 = """{"type":"about:blank","title":"Internal Server Error","status":500}"""
    private val request = Request(Method.GET, "/items")
    private val upstreamForm =
        Response(Status.OK).header("content-type", "application/x-www-form-urlencoded").body("error=denied")

    @Test
    fun `an unhandled exception becomes a bare 500 problem and reaches the hook`() {
        val failure = IllegalStateException("password=hunter2")
        val reported = mutableListOf<Exception>()
        val app = ProblemDetailsFilter(onUnhandled = { _, error -> reported += error }).then { throw failure }

        val response = app(request)

        assertEquals(Status.INTERNAL_SERVER_ERROR, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
        assertEquals(bare500, response.bodyString())
        assertContentEquals(listOf(failure), reported)
    }

    @Test
    fun `a missing parameter becomes a 400 problem naming it`() {
        val response = limitApp()(request)

        assertEquals(Status.BAD_REQUEST, response.status)
        assertEquals(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":"query 'limit' is required"}""",
            response.bodyString(),
        )
    }

    @Test
    fun `an unparsable parameter becomes a 400 problem naming it`() {
        val response = limitApp()(Request(Method.GET, "/items?limit=many"))

        assertEquals(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":"query 'limit' must be integer"}""",
            response.bodyString(),
        )
    }

    @Test
    fun `an unsupported content type becomes a 415 problem`() {
        val lens = Body.string(ContentType.TEXT_PLAIN, contentNegotiation = ContentNegotiation.Strict).toLens()
        val app = ProblemDetailsFilter().then { Response(Status.OK).body(lens(it)) }

        val response = app(Request(Method.POST, "/items").header("content-type", "application/xml").body("<a/>"))

        assertEquals(Status.UNSUPPORTED_MEDIA_TYPE, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
    }

    @Test
    fun `a lens failure on a response becomes a 500`() {
        val count = Header.int().required("x-count")
        val app = ProblemDetailsFilter(onUnhandled = { _, _ -> }).then { Response(Status.OK).also { count(it) } }

        val response = app(request)

        assertEquals(bare500, response.bodyString())
    }

    @Test
    fun `a response with another content type than the request becomes a 500 and reaches the hook`() {
        val lens = Body.string(ContentType.APPLICATION_JSON, contentNegotiation = ContentNegotiation.Strict).toLens()
        val upstream = Response(Status.OK).header("content-type", "text/html").body("<html/>")
        val reported = mutableListOf<Exception>()
        val app =
            ProblemDetailsFilter(onUnhandled = { _, error -> reported += error })
                .then { Response(Status.OK).body(lens(upstream)) }

        val response = app(request.header("content-type", "application/json"))

        assertEquals(bare500, response.bodyString())
        assertEquals(1, reported.size)
    }

    // The failure does not say which message it read, so these cannot be told from a bad request.
    @Test
    fun `a response with the content type of the request is still reported as the client's`() {
        val lens = Body.string(ContentType.APPLICATION_JSON, contentNegotiation = ContentNegotiation.Strict).toLens()
        val html = Response(Status.OK).header("content-type", "text/html")
        val untyped = Response(Status.OK)

        val statuses =
            listOf(
                ProblemDetailsFilter().then { Response(Status.OK).body(lens(html)) }(
                    request.header("content-type", "text/html"),
                ),
                ProblemDetailsFilter().then { Response(Status.OK).body(lens(untyped)) }(request),
            ).map { it.status }

        assertContentEquals(listOf(Status.UNSUPPORTED_MEDIA_TYPE, Status.UNSUPPORTED_MEDIA_TYPE), statuses)
    }

    @Test
    fun `a failure on a path segment, a form or a missing content type is the client's`() {
        val id = Path.int().of("id")
        val name = FormField.required("name")
        val webForm = Body.webForm(Validator.Strict, name).toLens()
        // Read from the form itself: no factory of the multipart body lens has one binary signature on every entry.
        val part = MultipartFormField.string().required("name")
        val text = Body.string(ContentType.TEXT_PLAIN, contentNegotiation = ContentNegotiation.Strict).toLens()
        val reads: Map<String, (Request) -> Unit> =
            mapOf(
                "path" to { _ -> id("many") },
                "form" to { webForm(it) },
                "multipart" to { _ -> part(MultipartForm()) },
                "multipart/mixed" to { _ -> part(MultipartForm()) },
                "content type" to { text(it) },
            )
        val requests =
            mapOf(
                "path" to request,
                "form" to
                    request
                        .header("content-type", "application/x-www-form-urlencoded; charset=utf-8")
                        .body("other=1"),
                "multipart" to request.header("content-type", "multipart/form-data; boundary=x"),
                "multipart/mixed" to request.header("content-type", "multipart/mixed; boundary=x"),
                "content type" to request.body("text"),
            )

        val statuses =
            reads.map { (kind, read) ->
                ProblemDetailsFilter().then { Response(Status.OK).also { _ -> read(it) } }(requests.getValue(kind)).status
            }

        assertContentEquals(
            listOf(
                Status.BAD_REQUEST,
                Status.BAD_REQUEST,
                Status.BAD_REQUEST,
                Status.BAD_REQUEST,
                Status.UNSUPPORTED_MEDIA_TYPE,
            ),
            statuses,
        )
    }

    @Test
    fun `a failure on a form the request does not have becomes a 500 and reaches the hook`() {
        val token = Body.webForm(Validator.Strict, FormField.required("access_token")).toLens()
        val part = MultipartFormField.string().required("name")
        val reported = mutableListOf<Exception>()
        val filter = ProblemDetailsFilter(onUnhandled = { _, error -> reported += error })
        val webFormApp = filter.then { Response(Status.OK).also { token(upstreamForm) } }
        val multipartApp = filter.then { Response(Status.OK).also { part(MultipartForm()) } }

        val bodies =
            listOf(
                webFormApp(request),
                webFormApp(request.header("content-type", "multipart/form-data; boundary=x")),
                multipartApp(request),
                multipartApp(request.header("content-type", "application/x-www-form-urlencoded")),
            ).map { it.bodyString() }

        assertContentEquals(List(4) { bare500 }, bodies)
        assertEquals(4, reported.size)
    }

    // Neither the form, the path segment nor the request says where it came from.
    @Test
    fun `an own form, path or request like the client's is still reported as the client's`() {
        val token = Body.webForm(Validator.Strict, FormField.required("access_token")).toLens()
        val id = Path.int().of("id")
        val limit = Query.int().required("limit")
        val formRequest = request.header("content-type", "application/x-www-form-urlencoded")

        val statuses =
            listOf(
                ProblemDetailsFilter().then { Response(Status.OK).also { token(upstreamForm) } }(formRequest),
                ProblemDetailsFilter().then { Response(Status.OK).also { id("not from the path") } }(request),
                ProblemDetailsFilter().then { Response(Status.OK).also { limit(Request(Method.GET, "/own")) } }(request),
            ).map { it.status }

        assertContentEquals(List(3) { Status.BAD_REQUEST }, statuses)
    }

    @Test
    fun `a bad form without a content type becomes a 500 when its lens does not check the type`() {
        val webForm = Body.webForm(Validator.Strict, ContentNegotiation.None, FormField.required("name")).toLens()
        val app = ProblemDetailsFilter(onUnhandled = { _, _ -> }).then { Response(Status.OK).also { _ -> webForm(it) } }

        val response = app(Request(Method.POST, "/items").body("other=1"))

        assertEquals(bare500, response.bodyString())
    }

    @Test
    fun `an unhandled exception is logged once without the query and headers by default`() {
        val failure = IllegalStateException("broken")
        val app = ProblemDetailsFilter().then { throw failure }

        val records =
            recordLogs { app(Request(Method.GET, "/items?token=hunter2").header("authorization", "Bearer hunter3")) }

        val record = records.single()
        assertEquals(Level.SEVERE, record.level)
        assertSame(failure, record.thrown)
        assertFalse(record.message.contains("hunter"), record.message)
    }

    @Test
    fun `a lens failure on something else than the request becomes a 500 and reaches the hook`() {
        val port = Query.required("PORT")
        val failure = LensFailure(Missing(port.meta), target = emptyMap<String, String>())
        val reported = mutableListOf<Exception>()
        val app = ProblemDetailsFilter(onUnhandled = { _, error -> reported += error }).then { throw failure }

        val response = app(request)

        assertEquals(bare500, response.bodyString())
        assertContentEquals(listOf(failure), reported)
    }

    @Test
    fun `an error that is not an exception propagates`() {
        val app = ProblemDetailsFilter().then { throw AssertionError("broken") }

        assertFailsWith<AssertionError> { app(request) }
    }

    @Test
    fun `the first matching mapper wins`() {
        val filter =
            ProblemDetailsFilter(
                listOf(
                    problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND, detail = it.message) },
                    problemFor<RuntimeException> { Problem(Status.CONFLICT) },
                ),
            )
        val app = filter.then { throw NoSuchElementException("no item") }

        val response = app(request)

        assertEquals(
            """{"type":"about:blank","title":"Not Found","status":404,"detail":"no item"}""",
            response.bodyString(),
        )
    }

    @Test
    fun `an exception no mapper handles becomes a 500`() {
        val filter =
            ProblemDetailsFilter(listOf(problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND) })) { _, _ -> }

        val response = filter.then { throw IllegalStateException() }(request)

        assertEquals(bare500, response.bodyString())
    }

    @Test
    fun `a throwing mapper and a throwing hook still give a bare 500`() {
        val failure = IllegalStateException("handler")
        val mapperFailure = IllegalArgumentException("mapper")
        val filter =
            ProblemDetailsFilter(listOf(ProblemMapper { _, _ -> throw mapperFailure })) { _, _ ->
                throw UnsupportedOperationException("hook")
            }

        val response = filter.then { throw failure }(request)

        assertEquals(bare500, response.bodyString())
        assertContentEquals(arrayOf<Throwable>(mapperFailure), failure.suppressed)
    }

    @Test
    fun `special characters in a problem are escaped as JSON`() {
        val problem = Problem(Status.BAD_REQUEST, detail = "\"a\\b\"\nc\u0001 žluť")

        val response = problem.toResponse()

        assertEquals(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":"\"a\\b\"\nc\u0001 žluť"}""",
            response.bodyString(),
        )
    }

    // System.Logger writes to java.util.logging when no other backend is installed.
    private fun recordLogs(block: () -> Unit): List<LogRecord> {
        val records = mutableListOf<LogRecord>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        val logger = Logger.getLogger(ProblemDetailsFilter::class.java.name)
        logger.addHandler(handler)
        try {
            block()
        } finally {
            logger.removeHandler(handler)
        }
        return records
    }

    private fun limitApp(): HttpHandler {
        val limit = Query.int().required("limit")
        return ProblemDetailsFilter().then { Response(Status.OK).body(limit(it).toString()) }
    }
}
