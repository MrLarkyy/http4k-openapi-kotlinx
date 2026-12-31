package io.github.mrlarkyy.http4k.extras.idempotency

import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class IdempotencyFilterTest {
    private val runs = AtomicInteger()

    @Test
    fun `a repeated request gets the stored response without running again`() {
        val app =
            app {
                Response(Status.CREATED)
                    .header("set-cookie", "a=1")
                    .header("set-cookie", "b=2")
                    .body("item ${runs.get()}")
            }
        app(post())

        val repeat = app(post())

        assertEquals(Status.CREATED, repeat.status)
        assertContentEquals(listOf("a=1", "b=2"), repeat.headerValues("set-cookie"))
        assertEquals("item 1", repeat.bodyString())
        assertEquals(1, runs.get())
    }

    @Test
    fun `a repeat while the first request is running is a conflict to retry`() {
        var app: HttpHandler? = null
        var inner: Response? = null
        app =
            app {
                inner = app?.invoke(post())
                Response(Status.OK)
            }

        app(post())

        assertEquals(Status.CONFLICT, inner?.status)
        assertEquals("1", inner?.header("retry-after"))
        assertEquals(1, runs.get())
    }

    @Test
    fun `a key used for another request is unprocessable`() {
        val app = app { Response(Status.OK) }
        app(post())

        val others =
            listOf(
                post().body("other"),
                post(path = "/other"),
                post().query("page", "2"),
                post().header("content-type", "text/plain"),
                Request(Method.PUT, "/items").header("Idempotency-Key", "k1").body("item"),
            )

        assertContentEquals(List(others.size) { Status.UNPROCESSABLE_ENTITY }, others.map { app(it).status })
        assertEquals(1, runs.get())
    }

    @Test
    fun `a key used on another host is unprocessable`() {
        val byHeader = app { Response(Status.OK) }
        val byUri = app { Response(Status.OK) }
        byHeader(post().header("host", "a.example"))
        byUri(post(path = "http://a.example/items").header("host", "proxy"))

        val otherHeader = byHeader(post().header("host", "b.example"))
        val otherUri = byUri(post(path = "http://b.example/items").header("host", "proxy"))

        assertEquals(Status.UNPROCESSABLE_ENTITY, otherHeader.status)
        assertEquals(Status.UNPROCESSABLE_ENTITY, otherUri.status)
        assertEquals(2, runs.get())
    }

    @Test
    fun `a host written in another case gets the stored response`() {
        val app = app { Response(Status.OK).body("item ${runs.get()}") }
        app(post().header("host", "a.example"))

        val repeat = app(post().header("host", "A.Example"))

        assertEquals("item 1", repeat.bodyString())
        assertEquals(1, runs.get())
    }

    @Test
    fun `an invalid or repeated key is rejected without being echoed`() {
        val app = app { Response(Status.OK) }
        val invalid = listOf("", "\"\"", "x".repeat(256), "with space", "kľúč", "a\"b", "a\\b")

        val responses = invalid.map { app(post(key = it)) } + app(post().header("Idempotency-Key", "k2"))

        assertContentEquals(List(8) { Status.BAD_REQUEST }, responses.map { it.status })
        assertEquals(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":""" +
                """"Exactly one Idempotency-Key header with 1 to 255 visible ASCII characters """ +
                """except quotes and backslashes is expected"}""",
            responses[3].bodyString(),
        )
        assertEquals(0, runs.get())
    }

    @Test
    fun `the longest key is accepted and quotes around a key do not change it`() {
        val app = app { Response(Status.OK) }

        app(post(key = "x".repeat(255)))
        app(post(key = "k1"))
        app(post(key = "\"k1\""))

        assertEquals(2, runs.get())
    }

    @Test
    fun `a response above the limit arrives whole and its repeat is a conflict`() {
        val app =
            app(IdempotencyOptions(maxResponseBytes = 4)) {
                Response(Status.OK).body(Body("0123456789".byteInputStream()))
            }

        val first = app(post())
        val repeat = app(post())

        assertEquals("0123456789", first.bodyString())
        assertEquals(Status.CONFLICT, repeat.status)
        assertNull(repeat.header("retry-after"))
        assertEquals(1, runs.get())
    }

    @Test
    fun `a request body above the limit is rejected whether its length is known or not`() {
        val app = app(IdempotencyOptions(maxRequestBytes = 4)) { Response(Status.OK) }

        val known = app(post().body("12345"))
        val unknown = app(post().body(Body("12345".byteInputStream())))

        assertEquals(Status.REQUEST_ENTITY_TOO_LARGE, known.status)
        assertEquals(Status.REQUEST_ENTITY_TOO_LARGE, unknown.status)
        assertEquals(0, runs.get())
    }

    @Test
    fun `a streamed request body reaches the handler whole, also after it was read before`() {
        val app =
            app { request ->
                Response(Status.OK).body(
                    request.body.stream
                        .readBytes()
                        .decodeToString(),
                )
            }
        val readBefore = post(key = "k2").body(Body(closingStream("payload")))
        readBefore.bodyString()

        val streamed = app(post().body(Body(closingStream("payload"))))
        val drained = app(readBefore)

        assertEquals("payload", streamed.bodyString())
        assertEquals("payload", drained.bodyString())
    }

    @Test
    fun `a throwing handler frees the key`() {
        val app =
            app {
                check(runs.get() > 1) { "boom" }
                Response(Status.OK)
            }
        runCatching { app(post()) }

        assertEquals(Status.OK, app(post()).status)
        assertEquals(2, runs.get())
    }

    @Test
    fun `a server error or a request to retry is not stored`() {
        val app =
            app { request ->
                Response(if (request.uri.path == "/busy") Status.TOO_MANY_REQUESTS else Status.BAD_GATEWAY)
            }

        app(post())
        app(post())
        app(post(key = "k2", path = "/busy"))
        app(post(key = "k2", path = "/busy"))

        assertEquals(4, runs.get())
    }

    @Test
    fun `a stored response expires`() {
        val clock = MutableClock()
        val app = app(store = InMemoryIdempotencyStore(clock = clock)) { Response(Status.OK) }
        app(post())
        clock.advance(Duration.ofHours(24))

        app(post())

        assertEquals(2, runs.get())
    }

    @Test
    fun `the same key of two clients runs twice`() {
        val app = app { Response(Status.OK) }

        app(post().header("x-client", "alice"))
        app(post().header("x-client", "bob"))

        assertEquals(2, runs.get())
    }

    @Test
    fun `a request without a key runs every time`() {
        val app = app { Response(Status.OK) }

        app(Request(Method.POST, "/items"))
        app(Request(Method.POST, "/items"))

        assertEquals(2, runs.get())
    }

    @Test
    fun `a request without a required key is rejected`() {
        val app = app(IdempotencyOptions(required = true)) { Response(Status.OK) }

        assertEquals(Status.BAD_REQUEST, app(Request(Method.POST, "/items")).status)
        assertEquals(0, runs.get())
    }

    @Test
    fun `a request stream that breaks partway fails instead of reaching the handler truncated`() {
        val app = app { Response(Status.OK) }

        val failure = assertFailsWith<IOException> { app(post().body(Body(breakingStream()))) }

        assertEquals("broken", failure.message)
        assertEquals(0, runs.get())
    }

    @Test
    fun `a response stream that breaks partway fails instead of being stored truncated`() {
        val app = app { Response(Status.OK).body(Body(breakingStream())) }

        assertFailsWith<IOException> { app(post()) }
        assertFailsWith<IOException> { app(post()) }

        assertEquals(2, runs.get())
    }

    @Test
    fun `a stream read to its end is closed`() {
        val requestStream = CloseRecordingStream("payload")
        val responseStream = CloseRecordingStream("answer")
        val app = app { Response(Status.OK).body(Body(responseStream)) }

        app(post().body(Body(requestStream)))

        assertEquals(listOf(true, true), listOf(requestStream.closed, responseStream.closed))
    }

    @Test
    fun `a store full of running requests is unavailable`() {
        val store = InMemoryIdempotencyStore(maxEntries = 1)
        store.claim("other", "f", Duration.ofMinutes(1))

        val response = app(store = store) { Response(Status.OK) }(post())

        assertEquals(Status.SERVICE_UNAVAILABLE, response.status)
        assertEquals(0, runs.get())
    }

    @Test
    fun `a store that fails to complete leaves the key claimed`() {
        val store =
            object : IdempotencyStore by InMemoryIdempotencyStore() {
                override fun complete(
                    key: String,
                    claimId: String,
                    response: StoredResponse,
                    keepFor: Duration,
                ): Unit = throw IOException("store down")
            }
        val app = app(store = store) { Response(Status.OK) }

        assertFailsWith<IOException> { app(post()) }

        assertEquals(Status.CONFLICT, app(post()).status)
        assertEquals(1, runs.get())
    }

    @Test
    fun `a failing release is added to the failure of the handler`() {
        val releaseFailure = IOException("store down")
        val store =
            object : IdempotencyStore by InMemoryIdempotencyStore() {
                override fun release(
                    key: String,
                    claimId: String,
                ): Unit = throw releaseFailure
            }
        val app = app(store = store) { error("handler") }

        val failure = assertFailsWith<IllegalStateException> { app(post()) }

        assertContentEquals(arrayOf<Throwable>(releaseFailure), failure.suppressed)
    }

    @Test
    fun `an error in the handler propagates through problem details and frees the key`() {
        val app =
            ProblemDetailsFilter().then(
                app {
                    if (runs.get() == 1) throw AssertionError("broken")
                    Response(Status.OK)
                },
            )

        assertFailsWith<AssertionError> { app(post()) }

        assertEquals(Status.OK, app(post()).status)
    }

    @Test
    fun `an option out of range is rejected`() {
        val invalid =
            listOf<() -> Any>(
                { IdempotencyOptions(maxKeyLength = 0) },
                { IdempotencyOptions(maxRequestBytes = Int.MAX_VALUE) },
                { IdempotencyOptions(maxResponseBytes = 0) },
                { IdempotencyOptions(claimFor = Duration.ZERO) },
                { IdempotencyOptions(keepFor = Duration.ofSeconds(-1)) },
                { InMemoryIdempotencyStore(maxEntries = 0) },
                { InMemoryIdempotencyStore(maxBytes = 0) },
            )

        invalid.map { assertFailsWith<IllegalArgumentException> { it() } }
    }

    // Real threads on purpose; the latch holds the handler until every other caller has been answered.
    @Test
    fun `parallel callers run the handler once`() {
        val others = CountDownLatch(15)
        val app =
            app {
                Response(if (others.await(30, TimeUnit.SECONDS)) Status.OK else Status.GATEWAY_TIMEOUT)
            }
        val pool = Executors.newFixedThreadPool(16)

        val statuses =
            pool
                .invokeAll(List(16) { Callable { app(post()).status.also { others.countDown() } } })
                .map { it.get() }
        pool.shutdown()

        assertEquals(mapOf(Status.OK to 1, Status.CONFLICT to 15), statuses.groupingBy { it }.eachCount())
        assertEquals(1, runs.get())
    }

    private fun app(
        options: IdempotencyOptions = IdempotencyOptions(),
        store: IdempotencyStore = InMemoryIdempotencyStore(),
        handler: HttpHandler,
    ): HttpHandler =
        IdempotencyFilter({ it.header("x-client").orEmpty() }, store, options).then { request ->
            runs.incrementAndGet()
            handler(request)
        }

    private fun post(
        key: String = "k1",
        path: String = "/items",
    ): Request = Request(Method.POST, path).header("Idempotency-Key", key).body("item")

    // Like a server stream: reading it again after it was closed fails.
    private fun closingStream(content: String): InputStream = BufferedInputStream(content.byteInputStream())

    // Delivers one chunk, fails once and then carries on, so that the lost chunk would go unnoticed.
    private fun breakingStream(): InputStream =
        object : InputStream() {
            private var reads = 0

            override fun read(): Int = throw UnsupportedOperationException()

            override fun read(
                buffer: ByteArray,
                offset: Int,
                length: Int,
            ): Int =
                when (++reads) {
                    1 -> "first-".toByteArray().also { it.copyInto(buffer, offset) }.size
                    2 -> throw IOException("broken")
                    3 -> "second".toByteArray().also { it.copyInto(buffer, offset) }.size
                    else -> -1
                }
        }

    private class CloseRecordingStream(
        content: String,
    ) : FilterInputStream(content.byteInputStream()) {
        var closed = false

        override fun close() {
            closed = true
            super.close()
        }
    }
}
