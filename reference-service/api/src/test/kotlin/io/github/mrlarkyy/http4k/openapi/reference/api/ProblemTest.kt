package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import org.http4k.core.Method
import org.http4k.core.Method.DELETE
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

private const val CUSTOMER = "3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20"
private const val UNKNOWN = "/orders/11111111-1111-1111-1111-111111111111"
private const val CORRUPTED = "22222222-2222-2222-2222-222222222222"
private const val MARKER = "marker-from-caller"

class ProblemTest {
    private val ports = InMemoryPorts().apply { corrupted = OrderId(UUID.fromString(CORRUPTED)) }
    private val api = ports.api()
    private var keys = 0

    private fun request(
        method: Method,
        path: String,
        body: String = "",
        contentType: String = "application/json",
    ) = Request(method, path)
        .header("Idempotency-Key", "k-${++keys}")
        .header("content-type", contentType)
        .body(body)

    private fun order(
        customer: String = CUSTOMER,
        sku: String = "SKU-1",
        quantity: Int = 1,
        minorUnits: Long = 100,
        currency: String = "EUR",
    ) = """{"customerId":"$customer","lines":[{"sku":"$sku","quantity":$quantity,""" +
        """"unitPrice":{"minorUnits":$minorUnits,"currency":"$currency"}}]}"""

    // Status, whether it is problem details, whether it has a request id, whether it repeats a marker.
    private fun Response.summary(): String {
        val problem = header("content-type") == "application/problem+json"
        val identified = !header("X-Request-Id").isNullOrEmpty()
        val leaks = MARKER in bodyString() || InMemoryPorts.CORRUPTION_MARKER in bodyString()
        return "${status.code} problem=$problem id=$identified leaks=$leaks"
    }

    private fun problem(status: Int): String = "$status problem=true id=true leaks=false"

    @Test
    fun `every error is problem details with a request id and no internal text`() {
        api(request(POST, "/orders", order()))
        val placed = "/orders/00000000-0000-0000-0000-000000000001"
        api(request(POST, "$placed/cancellation"))

        val answers =
            mapOf(
                "bad JSON" to api(request(POST, "/orders", "{$MARKER")),
                "missing key" to api(request(POST, "/orders", order()).removeHeader("Idempotency-Key")),
                "malformed path id" to api(request(GET, "/orders/$MARKER")),
                "unknown order" to api(request(GET, UNKNOWN)),
                "unknown path" to api(request(GET, "/nothing")),
                "wrong method" to api(request(DELETE, placed)),
                "wrong content type" to api(request(POST, "/orders", order(), contentType = "text/plain")),
                "body too large" to api(request(POST, "/orders", order(sku = "x".repeat(65 * 1024)))),
                "illegal transition" to api(request(POST, "$placed/payment")),
                "port failure" to api(request(GET, "/orders/$CORRUPTED")),
            )

        assertEquals(
            mapOf(
                "bad JSON" to problem(400),
                "missing key" to problem(400),
                "malformed path id" to problem(404),
                "unknown order" to problem(404),
                "unknown path" to problem(404),
                "wrong method" to problem(404),
                "wrong content type" to problem(415),
                "body too large" to problem(413),
                "illegal transition" to problem(409),
                "port failure" to problem(500),
            ),
            answers.mapValues { it.value.summary() },
        )
    }

    @Test
    fun `an invalid order is answered with 422 naming the field and not its value`() {
        val answers =
            listOf(
                order(customer = MARKER),
                order(sku = "a\\u0000b"),
                order(sku = MARKER.repeat(5)),
                order(quantity = 0),
                order(minorUnits = -1),
                order(currency = MARKER),
                order(quantity = 2, minorUnits = Long.MAX_VALUE),
                """{"customerId":"$CUSTOMER","lines":[]}""",
            ).map { api(request(POST, "/orders", it)) }

        assertEquals(List(answers.size) { problem(422) }, answers.map { it.summary() })
        assertContains(answers[0].bodyString(), "customerId must be a UUID")
        assertContains(answers[1].bodyString(), "lines[0].sku")
        assertContains(answers[2].bodyString(), "lines[0].sku")
        assertContains(answers[3].bodyString(), "lines[0].quantity")
        assertContains(answers[4].bodyString(), "lines[0].unitPrice.minorUnits")
        assertContains(answers[5].bodyString(), "lines[0].unitPrice.currency")
        assertContains(answers[6].bodyString(), "The order total is too large")
        assertContains(answers[7].bodyString(), "1 to 100 lines")
        assertEquals(0, ports.storedOrders.size)
    }
}
