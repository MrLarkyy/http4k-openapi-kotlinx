package io.github.mrlarkyy.http4k.extras.samples

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.etag.ETag
import kotlin.test.Test
import kotlin.test.assertEquals

class FilterStackTest {
    private var version = 1
    private val authentication = Filter { next -> { next(it) } }

    private fun stack(handler: HttpHandler): HttpHandler =
        filterStack(authentication, { "alice" }, { ETag("v$version", weak = false) }, handler)

    @Test
    fun `an error of the handler carries the request id`() {
        val app = stack { throw IllegalStateException("broken") }

        val response = app(Request(Method.GET, "/items/1").header("X-Request-Id", "abc-123"))

        assertEquals(Status.INTERNAL_SERVER_ERROR, response.status)
        assertEquals("abc-123", response.header("X-Request-Id"))
    }

    @Test
    fun `a keyed retry with a now stale If-Match replays the first response`() {
        val app =
            stack {
                version++
                Response(Status.OK).body("saved as v$version")
            }
        val request =
            Request(Method.PUT, "/items/1")
                .header("Idempotency-Key", "k-1")
                .header("If-Match", "\"v1\"")
                .body("pen")

        app(request)
        val retry = app(request)

        assertEquals(Status.OK, retry.status)
        assertEquals("saved as v2", retry.bodyString())
    }
}
