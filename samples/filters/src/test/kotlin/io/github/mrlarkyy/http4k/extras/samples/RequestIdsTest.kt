package io.github.mrlarkyy.http4k.extras.samples

import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals

class RequestIdsTest {
    @Test
    fun `the incoming request id reaches the outgoing call and the response`() {
        val outgoing = mutableListOf<String?>()
        val app =
            withRequestIds { request ->
                outgoing += request.header("X-Request-Id")
                Response(Status.OK)
            }

        val response = app(Request(Method.GET, "/items").header("X-Request-Id", "abc-123"))

        assertEquals(listOf<String?>("abc-123"), outgoing)
        assertEquals("abc-123", response.header("X-Request-Id"))
    }
}
