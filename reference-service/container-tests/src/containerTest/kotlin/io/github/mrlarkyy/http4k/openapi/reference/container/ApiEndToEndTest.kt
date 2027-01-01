package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.api.referenceApi
import io.github.mrlarkyy.http4k.openapi.reference.app.ReferenceApplication
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.github.mrlarkyy.http4k.openapi.reference.persistence.JooqTransactor
import io.opentelemetry.api.OpenTelemetry
import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.CREATED
import org.http4k.core.Status.Companion.OK
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import java.time.Clock
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

private const val NEW_ORDER =
    """{"customerId":"3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20",""" +
        """"lines":[{"sku":"SKU-1","quantity":2,"unitPrice":{"minorUnits":1250,"currency":"EUR"}}]}"""

class ApiEndToEndTest {
    private val database = PostgresTestDatabase.create()
    private val config = applicationConfig(database, KafkaTestBroker.createTopic())
    private val client = JavaHttpClient()

    @Test
    fun `two equal posts with one idempotency key store one order`() {
        ReferenceApplication(config, OpenTelemetry.noop()).use { application ->
            val request =
                Request(POST, "http://127.0.0.1:${application.port}/orders")
                    .header("Idempotency-Key", "end-to-end")
                    .header("Content-Type", "application/json")
                    .body(NEW_ORDER)

            val first = client(request)
            val second = client(request)

            assertEquals(CREATED, first.status)
            assertEquals(CREATED, second.status)
            assertEquals(first.bodyString(), second.bodyString())
            val context = DSL.using(database, SQLDialect.POSTGRES)
            assertEquals("1", context.fetchValue("select count(*) from orders").toString())
        }
    }

    @Test
    fun `the running service serves the document of the api handler`() {
        val transactor = JooqTransactor(database)
        val clock = Clock.systemUTC()
        val handler =
            referenceApi(
                PlaceOrder(transactor, clock, UUID::randomUUID),
                FindOrder(transactor),
                CancelOrder(transactor, clock),
                PayOrder(transactor, clock, UUID::randomUUID),
                FindPayment(transactor),
            )

        ReferenceApplication(config, OpenTelemetry.noop()).use { application ->
            val served = client(Request(GET, "http://127.0.0.1:${application.port}/openapi.json"))

            assertEquals(OK, served.status)
            assertEquals(handler(Request(GET, "/openapi.json")).bodyString(), served.bodyString())
        }
    }
}
