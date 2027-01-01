package io.github.mrlarkyy.http4k.extras.samples

import org.http4k.core.Filter
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals

class IdempotencyTest {
    @Test
    fun `a repeated key replays for the same client and runs for another one`() {
        var orders = 0
        val app =
            withIdempotency(Filter { next -> { next(it) } }, { requireNotNull(it.header("authorization")) }) {
                orders++
                Response(Status.CREATED).body("order $orders")
            }
        val request = Request(Method.POST, "/orders").header("idempotency-key", "k-1").body("pen")

        val first = app(request.header("authorization", "Bearer alice"))
        val repeated = app(request.header("authorization", "Bearer alice"))
        val other = app(request.header("authorization", "Bearer bob"))

        assertEquals(listOf("order 1", "order 1", "order 2"), listOf(first, repeated, other).map { it.bodyString() })
        assertEquals(2, orders)
    }
}
