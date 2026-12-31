package io.github.mrlarkyy.http4k.extras.requestid

import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RequestIdPropagationTest {
    private val propagation = RequestIdPropagation(generate = { "generated" })
    private val request = Request(Method.GET, "/items")

    /** Answers with the ids the request carries. */
    private val echo: HttpHandler = { Response(Status.OK).body(it.headerValues("x-request-id").joinToString("|")) }

    @Test
    fun `a valid incoming id reaches the handler and the response`() {
        val response = propagation.server.then(echo)(request.header("x-request-id", "Ab9-_.:+/="))

        assertEquals("Ab9-_.:+/=", response.bodyString())
        assertContentEquals(listOf("Ab9-_.:+/="), response.headerValues("x-request-id"))
    }

    @Test
    fun `a missing or invalid incoming id is replaced by a generated one`() {
        val app = propagation.server.then(echo)
        val requests =
            listOf(
                request,
                request.header("x-request-id", ""),
                request.header("x-request-id", "a".repeat(129)),
                request.header("x-request-id", "a b"),
                request.header("x-request-id", "a,b"),
                request.header("x-request-id", "a\"b"),
                request.header("x-request-id", "é"),
                request.header("x-request-id", "one").header("x-request-id", "two"),
            )

        val responses = requests.map(app)

        assertContentEquals(List(8) { "generated" }, responses.map { it.bodyString() })
        assertContentEquals(List(8) { "generated" }, responses.map { it.header("x-request-id") })
    }

    @Test
    fun `an id of the longest accepted length is kept`() {
        val response = propagation.server.then(echo)(request.header("x-request-id", "a".repeat(128)))

        assertEquals("a".repeat(128), response.bodyString())
    }

    @Test
    fun `an id the handler sets on the response is replaced`() {
        val app = propagation.server.then { Response(Status.OK).header("X-Request-ID", "other") }

        val response = app(request.header("x-request-id", "mine"))

        assertContentEquals(listOf("mine"), response.headerValues("x-request-id"))
    }

    @Test
    fun `an outgoing request carries the current id unless it names its own`() {
        val downstream = propagation.client.then(echo)
        val app =
            propagation.server.then {
                val forwarded = downstream(Request(Method.GET, "/stock")).bodyString()
                val explicit = downstream(Request(Method.GET, "/stock").header("x-request-id", "own")).bodyString()
                Response(Status.OK).body("$forwarded $explicit")
            }

        val response = app(request.header("x-request-id", "incoming"))

        assertEquals("incoming own", response.bodyString())
        assertEquals("", downstream(request).bodyString())
    }

    @Test
    fun `the previous id is back after a nested server and after a failing handler`() {
        val inner = propagation.server.then(echo)
        val failing = propagation.server.then { throw IllegalStateException("broken") }
        val seen = mutableListOf<String?>()
        val outer =
            propagation.server.then {
                inner(request.header("x-request-id", "inner"))
                seen += propagation.current()
                assertFailsWith<IllegalStateException> { failing(request.header("x-request-id", "failing")) }
                seen += propagation.current()
                Response(Status.OK)
            }

        outer(request.header("x-request-id", "outer"))

        assertContentEquals(listOf("outer", "outer"), seen)
        assertNull(propagation.current())
    }

    @Test
    fun `another thread has the id only when it is passed on with withId`() {
        val downstream = propagation.client.then(echo)
        val executor = Executors.newSingleThreadExecutor()
        val app =
            propagation.server.then {
                val id = propagation.current().orEmpty()
                val without = executor.submit(Callable { downstream(request).bodyString() }).get()
                val passed =
                    executor.submit(Callable { propagation.withId(id) { downstream(request).bodyString() } }).get()
                Response(Status.OK).body("[$without] [$passed]")
            }

        val response = app(request.header("x-request-id", "hop"))
        executor.shutdown()

        assertEquals("[] [hop]", response.bodyString())
    }

    @Test
    fun `withId restores the previous id after its block returns or throws`() {
        val seen = mutableListOf<String?>()

        propagation.withId("outer") {
            propagation.withId("inner") { seen += propagation.current() }
            seen += propagation.current()
            assertFailsWith<IllegalStateException> { propagation.withId("failing") { error("broken") } }
            seen += propagation.current()
            propagation.withId(null) { seen += propagation.current() }
            seen += propagation.current()
        }
        seen += propagation.current()

        assertContentEquals(listOf("inner", "outer", "outer", null, "outer", null), seen)
    }

    @Test
    fun `a custom maximum length bounds the accepted ids`() {
        val app = RequestIdPropagation(maxLength = 4, generate = { "gen" }).server.then(echo)

        val ids = listOf("abcd", "abcde").map { app(request.header("x-request-id", it)).bodyString() }

        assertContentEquals(listOf("abcd", "gen"), ids)
    }

    @Test
    fun `a maximum length that is not positive is rejected`() {
        val failure = assertFailsWith<IllegalArgumentException> { RequestIdPropagation(maxLength = 0) }

        assertEquals("maxLength must be positive, was 0", failure.message)
    }

    @Test
    fun `a generated id is a UUID by default`() {
        val id = RequestIdPropagation().server.then(echo)(request).bodyString()

        assertEquals(id, UUID.fromString(id).toString())
    }

    @Test
    fun `a problem response and an idempotent replay carry the id of their own request`() {
        val failing = propagation.server.then(ProblemDetailsFilter(onUnhandled = { _, _ -> })).then { error("broken") }
        val idempotent =
            propagation.server
                .then(IdempotencyFilter(clientOf = { "client" }))
                .then { Response(Status.CREATED) }
        val post = Request(Method.POST, "/items").header("idempotency-key", "k1")

        val problem = failing(request.header("x-request-id", "failed"))
        idempotent(post.header("x-request-id", "first"))
        val replay = idempotent(post.header("x-request-id", "second"))

        assertEquals("failed", problem.header("x-request-id"))
        assertContentEquals(listOf("second"), replay.headerValues("x-request-id"))
    }

    @Test
    fun `an invalid generated id fails the request without showing it`() {
        val app = RequestIdPropagation(generate = { "not valid" }).server.then(echo)

        val failure = assertFailsWith<IllegalStateException> { app(request) }

        assertEquals(
            "The request id returned by generate is not 1 to 128 ASCII letters, digits or - _ . : + / =",
            failure.message,
        )
    }

    @Test
    fun `an invalid id passed to withId fails without showing it`() {
        val failure = assertFailsWith<IllegalArgumentException> { propagation.withId("not valid") {} }

        assertEquals(
            "The request id passed to withId is not 1 to 128 ASCII letters, digits or - _ . : + / =",
            failure.message,
        )
    }
}
