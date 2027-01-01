package io.github.mrlarkyy.http4k.openapi.reference.app

import io.github.mrlarkyy.http4k.openapi.reference.api.referenceApi
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.trace.SdkTracerProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.sql.SQLException
import java.time.Clock
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class StructuredLogTest {
    private var databaseFailure: Exception = IllegalStateException("No transaction is expected")

    private val transactor =
        object : Transactor {
            override fun <T> inTransaction(block: (UnitOfWork) -> T): T = throw databaseFailure
        }

    private val telemetry =
        OpenTelemetrySdk
            .builder()
            .setTracerProvider(SdkTracerProvider.builder().build())
            .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
            .build()

    private val api =
        referenceApi(
            PlaceOrder(transactor, Clock.systemUTC(), UUID::randomUUID),
            FindOrder(transactor),
            CancelOrder(transactor, Clock.systemUTC()),
            PayOrder(transactor, Clock.systemUTC(), UUID::randomUUID),
            FindPayment(transactor),
            openTelemetry = telemetry,
        )

    @Test
    fun `a request is logged as a json line with its trace id and nothing the client sent`() {
        val request =
            Request(Method.POST, "/orders?note=marker-query")
                .header("User-Agent", "marker-agent")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", "log-test")
                .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                .body("""{"customerId":"6f1c2b9e-9a57-4d0e-8f43-2b7a1c5d9e10","lines":[]}""")

        val (response, logged) = logging(request)

        val line = logged.lines().single { "request handled" in it }.let { Json.parseToJsonElement(it).jsonObject }
        val mdc = line.getValue("mdc").jsonObject
        val fields = line.getValue("kvpList").jsonArray.flatMap { it.jsonObject.entries }
        assertEquals(Status.UNPROCESSABLE_ENTITY, response.status)
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", mdc.getValue("trace_id").jsonPrimitive.content)
        assertEquals(response.header("X-Request-Id"), mdc.getValue("requestId").jsonPrimitive.content)
        assertEquals(
            mapOf("method" to "POST", "route" to "/orders", "status" to "422"),
            fields.associate { it.key to it.value.jsonPrimitive.content } - "durationMs",
        )
        assertFalse("marker-" in logged)
        assertFalse("6f1c2b9e-9a57-4d0e-8f43-2b7a1c5d9e10" in logged)
    }

    @Test
    fun `an unhandled failure is logged without the messages of its causes`() {
        val row = SQLException("Key (customer_id)=(marker-customer) already exists")
        databaseFailure = IllegalStateException("cannot store the order of marker-customer", row)

        val (response, logged) = logging(Request(Method.GET, "/orders/00000000-0000-0000-0000-000000000001"))

        assertEquals(Status.INTERNAL_SERVER_ERROR, response.status)
        assertContains(logged, "java.sql.SQLException")
        assertFalse("marker-customer" in logged)
    }

    private fun logging(request: Request): Pair<Response, String> {
        val output = ByteArrayOutputStream()
        val standardOut = System.out
        System.setOut(PrintStream(output, true, Charsets.UTF_8))
        val response =
            try {
                api(request)
            } finally {
                System.setOut(standardOut)
            }
        return response to output.toString(Charsets.UTF_8)
    }
}
