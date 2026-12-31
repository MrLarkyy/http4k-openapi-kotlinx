package io.github.mrlarkyy.http4k.openapi.reference.api

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.CREATED
import org.http4k.core.Status.Companion.OK
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

private const val NEW_ORDER =
    """{"customerId":"3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20",""" +
        """"lines":[{"sku":"SKU-1","quantity":2,"unitPrice":{"minorUnits":1250,"currency":"EUR"}}]}"""
private const val ORDER_PATH = "/orders/00000000-0000-0000-0000-000000000001"

class OrderApiTest {
    private val ports = InMemoryPorts()
    private val api = ports.api()

    private fun post(
        path: String,
        key: String,
        body: String = "",
        requestId: String = "request-1",
    ) = api(
        Request(POST, path)
            .header("Idempotency-Key", key)
            .header("content-type", "application/json")
            .header("X-Request-Id", requestId)
            .body(body),
    )

    @Test
    fun `creating an order twice with one key creates it once and repeats the response`() {
        val first = post("/orders", "k-1", NEW_ORDER, requestId = "first-attempt")
        val second = post("/orders", "k-1", NEW_ORDER, requestId = "second-attempt")

        assertEquals("first-attempt", first.header("X-Request-Id"))
        assertEquals("second-attempt", second.header("X-Request-Id"))
        assertEquals(CREATED, first.status)
        assertEquals(ORDER_PATH, first.header("Location"))
        assertEquals(CREATED, second.status)
        assertEquals(first.bodyString(), second.bodyString())
        assertEquals(1, ports.storedOrders.size)
    }

    @Test
    fun `a placed order is paid and read back with its payment`() {
        post("/orders", "k-1", NEW_ORDER)

        val paid = post("$ORDER_PATH/payment", "k-2")

        assertEquals(CREATED, paid.status)
        assertContains(paid.bodyString(), """"amount":{"minorUnits":2500,"currency":"EUR"}""")
        assertEquals(paid.bodyString(), api(Request(GET, "$ORDER_PATH/payment")).bodyString())
        assertContains(api(Request(GET, ORDER_PATH)).bodyString(), """"status":"PAID"""")
    }

    @Test
    fun `reading an order and its payment does not wait for its lock`() {
        post("/orders", "k-1", NEW_ORDER)
        post("$ORDER_PATH/payment", "k-2")
        ports.lockedElsewhere = ports.storedOrders.keys.single()

        assertEquals(OK, api(Request(GET, ORDER_PATH)).status)
        assertEquals(OK, api(Request(GET, "$ORDER_PATH/payment")).status)
    }

    @Test
    fun `a placed order is cancelled and read as cancelled`() {
        post("/orders", "k-1", NEW_ORDER)

        val cancelled = post("$ORDER_PATH/cancellation", "k-2")

        assertEquals(OK, cancelled.status)
        assertContains(api(Request(GET, ORDER_PATH)).bodyString(), """"status":"CANCELLED"""")
    }
}
