package io.github.mrlarkyy.http4k.extras.samples

import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ProblemDetailsTest {
    @Test
    fun `a mapped exception is answered with its status`() {
        val app = withProblemDetails { throw NoSuchElementException("item 42") }

        val response = app(Request(Method.GET, "/items/42"))

        assertEquals(Status.NOT_FOUND, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
    }

    @Test
    fun `an unmapped exception is answered with a 500 without its message`() {
        val app = withProblemDetails { throw IllegalStateException("secret-connection-string") }

        val response = app(Request(Method.GET, "/items/42"))

        assertEquals(Status.INTERNAL_SERVER_ERROR, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
        assertFalse("secret-connection-string" in response.bodyString())
    }
}
