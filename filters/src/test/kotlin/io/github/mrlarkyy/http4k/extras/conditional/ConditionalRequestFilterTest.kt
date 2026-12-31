package io.github.mrlarkyy.http4k.extras.conditional

import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyOptions
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.etag.ETag
import org.http4k.core.then
import org.http4k.filter.ResponseFilters
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ConditionalRequestFilterTest {
    private val runs = AtomicInteger()
    private val get = Request(Method.GET, "/items/1")
    private val put = Request(Method.PUT, "/items/1")

    @Test
    fun `a GET whose If-None-Match names the tag of the response is not modified`() {
        val cases =
            listOf(
                "\"a\"" to get.header("if-none-match", "\"a\""),
                "\"a\"" to get.header("if-none-match", " \"x\" ,, W/\"y\",\t\"a\" "),
                "\"a\"" to get.header("if-none-match", "\"x\"").header("if-none-match", "\"a\""),
                "\"a\"" to get.header("if-none-match", "*"),
                "\"a\"" to get.header("if-none-match", "W/\"a\""),
                "\"a,b\"" to get.header("if-none-match", "\"a,b\""),
                "\"\"" to get.header("if-none-match", "\"\""),
            )

        val responses = cases.map { (tag, request) -> reading(tag)(request) }

        assertContentEquals(List(7) { Status.NOT_MODIFIED }, responses.map { it.status })
        assertContentEquals(List(7) { "" }, responses.map { it.bodyString() })
    }

    @Test
    fun `a GET without a matching tag gets the response of the handler`() {
        val tagged = Response(Status.OK).header("etag", "\"a\"").body("item")
        val cases =
            listOf(
                tagged to "\"b\"",
                tagged to "a",
                tagged to "\"a\", broken",
                tagged to "\"a\" \"b\"",
                tagged to "w/\"a\"",
                tagged to "*, \"b\"",
                tagged to "",
                Response(Status.OK).body("item") to "\"a\"",
                Response(Status.OK).header("etag", "a").body("item") to "\"a\"",
                tagged.header("etag", "\"a\"") to "\"a\"",
                Response(Status.NOT_FOUND).header("etag", "\"a\"").body("item") to "\"a\"",
                Response(Status.NOT_FOUND).body("item") to "*",
            )

        val responses =
            cases.map { (response, field) ->
                filter().then { response }(get.header("if-none-match", field))
            }

        assertContentEquals(cases.map { it.first }, responses)
    }

    @Test
    fun `a not modified response keeps the headers of the response except those of its body`() {
        val app =
            filter().then {
                Response(Status.OK)
                    .header("ETag", "\"a\"")
                    .header("Content-Type", "text/plain")
                    .header("Content-Length", "4")
                    .header("Content-Encoding", "identity")
                    .header("Content-Language", "en")
                    .header("Content-Range", "bytes 0-3/4")
                    .header("Content-Disposition", "inline")
                    .header("Content-Digest", "sha-256=:AA==:")
                    .header("Repr-Digest", "sha-256=:AA==:")
                    .header("Transfer-Encoding", "chunked")
                    .header("Trailer", "Expires")
                    .header("Last-Modified", "Thu, 31 Dec 2026 00:00:00 GMT")
                    .header("Content-Location", "/items/1")
                    .header("Vary", "Accept")
                    .header("Cache-Control", "no-cache")
                    .header("Set-Cookie", "a=1")
                    .header("Set-Cookie", "b=2")
                    .header("Access-Control-Allow-Origin", "*")
                    .body("item")
            }

        val response = app(get.header("if-none-match", "\"a\""))

        assertContentEquals(
            listOf(
                "ETag" to "\"a\"",
                "Content-Location" to "/items/1",
                "Vary" to "Accept",
                "Cache-Control" to "no-cache",
                "Set-Cookie" to "a=1",
                "Set-Cookie" to "b=2",
                "Access-Control-Allow-Origin" to "*",
            ),
            response.headers,
        )
    }

    @Test
    fun `a discarded streamed body is closed`() {
        var closed = false
        val stream =
            object : FilterInputStream(ByteArrayInputStream("item".toByteArray())) {
                override fun close() {
                    closed = true
                }
            }
        val app = filter().then { Response(Status.OK).header("etag", "\"a\"").body(Body(stream)) }

        app(get.header("if-none-match", "\"a\""))

        assertTrue(closed)
    }

    @Test
    fun `a discarded body that fails to close does not replace the answer`() {
        val app =
            filter().then {
                val stream =
                    object : FilterInputStream(ByteArrayInputStream("item".toByteArray())) {
                        override fun close(): Unit = throw IOException("broken pipe")
                    }
                Response(Status.OK).header("etag", "\"a\"").body(Body(stream))
            }

        val statuses =
            listOf(get.header("if-none-match", "\"a\""), get.header("if-match", "\"b\"")).map { app(it).status }

        assertContentEquals(listOf(Status.NOT_MODIFIED, Status.PRECONDITION_FAILED), statuses)
    }

    @Test
    fun `any tag matches a successful GET response without an ETag and keeps its Last-Modified`() {
        val app =
            filter().then {
                Response(Status.OK).header("Last-Modified", "Thu, 31 Dec 2026 00:00:00 GMT").body("item")
            }

        val notModified = app(get.header("if-none-match", "*"))
        val held = app(get.header("if-match", "*"))

        assertEquals(Status.NOT_MODIFIED, notModified.status)
        assertContentEquals(listOf("Last-Modified" to "Thu, 31 Dec 2026 00:00:00 GMT"), notModified.headers)
        assertEquals(Status.OK, held.status)
    }

    @Test
    fun `a list of tags in If-Match fails on a GET response without a single well-formed ETag`() {
        val responses =
            listOf(
                Response(Status.OK),
                Response(Status.OK).header("etag", "a"),
                Response(Status.OK).header("etag", "\"a\"").header("etag", "\"a\""),
                Response(Status.NOT_MODIFIED),
            )

        val statuses = responses.map { response -> filter().then { response }(get.header("if-match", "\"a\"")).status }

        assertContentEquals(List(4) { Status.PRECONDITION_FAILED }, statuses)
    }

    @Test
    fun `a GET with an If-Match that holds gets the response of the handler`() {
        val response = reading("\"a\"")(get.header("if-match", "\"a\""))

        assertEquals(Status.OK, response.status)
        assertEquals("item", response.bodyString())
    }

    @Test
    fun `If-Match is judged when EtagSupport has already answered not modified`() {
        val app = filter().then(ResponseFilters.EtagSupport()).then { Response(Status.OK).body("item") }
        val tag = app(get).header("etag").orEmpty()
        val cached = get.header("if-none-match", tag)

        val statuses =
            listOf(
                cached.header("if-match", tag),
                cached.header("if-match", "\"other\""),
            ).map { app(it).status }

        assertContentEquals(listOf(Status.NOT_MODIFIED, Status.PRECONDITION_FAILED), statuses)
    }

    @Test
    fun `the current tag is asked for once per write with preconditions and not otherwise`() {
        val asked = mutableListOf<Method>()
        val app =
            ConditionalRequestFilter {
                asked += it.method
                ETag("a", weak = false)
            }.then { Response(Status.OK).header("etag", "\"a\"") }

        app(get.header("if-match", "\"a\""))
        app(put)
        app(put.header("if-match", "\"a\"").header("if-none-match", "\"b\""))

        assertContentEquals(listOf(Method.PUT), asked)
    }

    @Test
    fun `a HEAD request is evaluated and answered without a body`() {
        val app = reading("\"a\"")
        val head = Request(Method.HEAD, "/items/1")

        val notModified = app(head.header("if-none-match", "\"a\""))
        val failed = app(head.header("if-match", "\"b\""))

        assertEquals(Status.NOT_MODIFIED, notModified.status)
        assertEquals(Status.PRECONDITION_FAILED, failed.status)
        assertEquals("", failed.bodyString())
    }

    @Test
    fun `a write with an If-Match that does not hold fails without reaching the handler`() {
        val cases =
            listOf(
                ETag("a", weak = false) to "\"b\"",
                ETag("a", weak = false) to "W/\"a\"",
                ETag("a", weak = false) to "",
                null to "\"a\"",
                null to "*",
            )
        val methods = listOf(Method.POST, Method.PUT, Method.PATCH, Method.DELETE)

        val statuses =
            methods.flatMap { method ->
                cases.map { (current, field) ->
                    writing(current)(Request(method, "/items/1").header("if-match", field)).status
                }
            }

        assertContentEquals(List(20) { Status.PRECONDITION_FAILED }, statuses)
        assertEquals(0, runs.get())
    }

    @Test
    fun `a write with an If-Match that holds reaches the handler`() {
        val app = writing(ETag("a", weak = false))

        val statuses = listOf("\"a\"", "*").map { app(put.header("if-match", it)).status }

        assertContentEquals(listOf(Status.NO_CONTENT, Status.NO_CONTENT), statuses)
        assertEquals(2, runs.get())
    }

    @Test
    fun `a write with If-None-Match any runs only when the resource does not exist`() {
        val create = put.header("if-none-match", "*")

        val existing = writing(ETag("a", weak = false))(create)
        val missing = writing(null)(create)

        assertEquals(Status.PRECONDITION_FAILED, existing.status)
        assertEquals(Status.NO_CONTENT, missing.status)
        assertEquals(1, runs.get())
    }

    // The table of RFC 9110 section 8.8.3.2: strong comparison for If-Match, weak comparison for If-None-Match.
    @Test
    fun `tags are compared strongly for If-Match and weakly for If-None-Match`() {
        val rows =
            listOf(
                "W/\"1\"" to ETag("1", weak = true),
                "W/\"1\"" to ETag("2", weak = true),
                "W/\"1\"" to ETag("1", weak = false),
                "\"1\"" to ETag("1", weak = false),
            )

        val ifMatch = rows.map { (sent, current) -> writing(current)(put.header("if-match", sent)).status }
        val ifNoneMatch = rows.map { (sent, current) -> writing(current)(put.header("if-none-match", sent)).status }
        val reads =
            rows.map { (sent, current) ->
                reading(current.toHeaderString())(get.header("if-none-match", sent)).status
            }

        assertContentEquals(
            listOf(Status.PRECONDITION_FAILED, Status.PRECONDITION_FAILED, Status.PRECONDITION_FAILED, Status.NO_CONTENT),
            ifMatch,
        )
        assertContentEquals(
            listOf(Status.PRECONDITION_FAILED, Status.NO_CONTENT, Status.PRECONDITION_FAILED, Status.PRECONDITION_FAILED),
            ifNoneMatch,
        )
        assertContentEquals(listOf(Status.NOT_MODIFIED, Status.OK, Status.NOT_MODIFIED, Status.NOT_MODIFIED), reads)
    }

    @Test
    fun `a failing If-Match wins over a matching If-None-Match on GET`() {
        val response = reading("\"a\"")(get.header("if-match", "\"b\"").header("if-none-match", "\"a\""))

        assertEquals(Status.PRECONDITION_FAILED, response.status)
    }

    @Test
    fun `a malformed precondition of a write or If-Match of a GET is a bad request`() {
        val app = writing(ETag("a", weak = false))
        val requests =
            listOf(
                put.header("if-match", "a"),
                put.header("if-none-match", "a"),
                get.header("if-match", "a"),
            )

        val statuses = requests.map { app(it).status }

        assertContentEquals(List(3) { Status.BAD_REQUEST }, statuses)
        assertEquals(0, runs.get())
    }

    @Test
    fun `other methods pass with their preconditions unevaluated`() {
        val covered = setOf(Method.GET, Method.HEAD, Method.POST, Method.PUT, Method.PATCH, Method.DELETE)
        val others = Method.entries - covered
        val app = writing(null)

        val statuses = others.map { app(Request(it, "/items/1").header("if-match", "broken")).status }

        assertContentEquals(List(others.size) { Status.NO_CONTENT }, statuses)
    }

    @Test
    fun `a list naming the tag of EtagSupport is not modified`() {
        val app = filter().then(ResponseFilters.EtagSupport()).then { Response(Status.OK).body("item") }
        val tag = app(get).header("etag").orEmpty()

        val response = app(get.header("if-none-match", "\"x\", $tag"))

        assertEquals(Status.NOT_MODIFIED, response.status)
    }

    @Test
    fun `a keyed retry whose If-Match became stale replays the first response`() {
        var version = "1"
        val app =
            IdempotencyFilter(clientOf = { "client" }, options = IdempotencyOptions(methods = setOf(Method.PUT)))
                .then(ConditionalRequestFilter { ETag(version, weak = false) })
                .then {
                    runs.incrementAndGet()
                    version = "2"
                    Response(Status.NO_CONTENT)
                }
        val request = put.header("if-match", "\"1\"").header("idempotency-key", "k1")
        app(request)

        val retry = app(request)

        assertEquals(Status.NO_CONTENT, retry.status)
        assertEquals(1, runs.get())
    }

    @Test
    fun `a current tag given with quotes fails the request`() {
        val app = writing(ETag("\"a\"", weak = false))

        val failure = assertFailsWith<IllegalArgumentException> { app(put.header("if-match", "\"a\"")) }

        assertEquals(
            "currentETag returned an invalid ETag.value for PUT /items/1: " +
                "it must be given without quotes and contain no spaces or control characters",
            failure.message,
        )
    }

    private fun filter(): ConditionalRequestFilter = ConditionalRequestFilter { null }

    private fun reading(tag: String): HttpHandler = filter().then { Response(Status.OK).header("etag", tag).body("item") }

    private fun writing(current: ETag?): HttpHandler =
        ConditionalRequestFilter { current }.then {
            runs.incrementAndGet()
            Response(Status.NO_CONTENT)
        }
}
