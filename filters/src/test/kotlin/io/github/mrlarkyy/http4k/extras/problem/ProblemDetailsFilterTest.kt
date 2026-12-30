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
import org.http4k.lens.Header
import org.http4k.lens.Query
import org.http4k.lens.int
import org.http4k.lens.string
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ProblemDetailsFilterTest {
    private val bare500 = """{"type":"about:blank","title":"Internal Server Error","status":500}"""
    private val request = Request(Method.GET, "/items")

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

    private fun limitApp(): HttpHandler {
        val limit = Query.int().required("limit")
        return ProblemDetailsFilter().then { Response(Status.OK).body(limit(it).toString()) }
    }
}
