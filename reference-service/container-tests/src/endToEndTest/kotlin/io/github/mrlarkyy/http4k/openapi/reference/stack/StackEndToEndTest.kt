package io.github.mrlarkyy.http4k.openapi.reference.stack

import io.github.mrlarkyy.http4k.openapi.reference.client.Money
import io.github.mrlarkyy.http4k.openapi.reference.client.NewOrder
import io.github.mrlarkyy.http4k.openapi.reference.client.Order
import io.github.mrlarkyy.http4k.openapi.reference.client.OrderClient
import io.github.mrlarkyy.http4k.openapi.reference.client.OrderLine
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

private val TIMEOUT = Duration.ofMinutes(2)
private val POLL_PAUSE = Duration.ofMillis(500)

class StackEndToEndTest {
    private val client = OrderClient(StackAddresses.service)
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val customer = UUID.randomUUID()

    @BeforeTest
    fun requireTheStack() {
        val service = StackAddresses.service
        try {
            Socket().use { it.connect(InetSocketAddress(service.host, service.port), 2_000) }
        } catch (e: IOException) {
            fail("Nothing listens on $service: run `docker compose up` in reference-service", e)
        }
    }

    @AfterTest
    fun close() {
        client.close()
        http.close()
    }

    @Test
    fun `a payment sent twice is counted once`() {
        val first = place(minorUnits = 300)
        val second = place(minorUnits = 500)
        val key = UUID.randomUUID().toString()

        val paid = client.payOrder(first.id(), key)
        val repeated = client.payOrder(first.id(), key)
        client.payOrder(second.id(), UUID.randomUUID().toString())

        assertEquals(paid, repeated)
        // Waiting for the whole amount: a payment counted twice overshoots the numbers below.
        val spend = await("spend of customer $customer") { spend()?.takeIf { it.second >= 800 } }
        assertEquals(2L to 800L, spend)
    }

    @Test
    fun `a trace of a payment reaches grafana`() {
        val order = place(minorUnits = 100)
        val traceId = UUID.randomUUID().toString().replace("-", "")
        val payment =
            HttpRequest
                .newBuilder(StackAddresses.service.resolve("/orders/${order.id()}/payment"))
                .timeout(Duration.ofSeconds(30))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("traceparent", "00-$traceId-00f067aa0ba902b7-01")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build()

        assertEquals(201, http.send(payment, HttpResponse.BodyHandlers.discarding()).statusCode())

        // Tempo answers 404 until the first span arrived. Only a payment has a consumer span.
        await("the server and the consumer span of trace $traceId") {
            trace(traceId)?.takeIf { "SPAN_KIND_SERVER" in it && "SPAN_KIND_CONSUMER" in it }
        }
    }

    private fun place(minorUnits: Long): Order =
        client.placeOrder(
            NewOrder(customer.toString(), listOf(OrderLine("SKU-1", 1, Money(minorUnits, "EUR")))),
            UUID.randomUUID().toString(),
        )

    /** Paid orders and total of [customer] in euros, null while nothing was counted. */
    private fun spend(): Pair<Long, Long>? =
        DriverManager
            .getConnection(
                StackAddresses.DATABASE_URL,
                StackAddresses.DATABASE_USER,
                StackAddresses.DATABASE_PASSWORD,
            ).use { connection ->
                connection
                    .prepareStatement(
                        "select paid_orders, total_minor from customer_spend where customer_id = ? and currency = 'EUR'",
                    ).use { statement ->
                        statement.setObject(1, customer)
                        statement.executeQuery().use { rows ->
                            if (rows.next()) rows.getLong(1) to rows.getLong(2) else null
                        }
                    }
            }

    private fun trace(traceId: String): String? {
        val request =
            HttpRequest
                .newBuilder(URI.create("${StackAddresses.TRACES}/$traceId"))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.body().takeIf { response.statusCode() == 200 }
    }

    private fun <T : Any> await(
        what: String,
        find: () -> T?,
    ): T {
        val deadline = System.nanoTime() + TIMEOUT.toNanos()
        while (true) {
            find()?.let { return it }
            check(System.nanoTime() < deadline) { "No $what after $TIMEOUT" }
            Thread.sleep(POLL_PAUSE)
        }
    }
}
