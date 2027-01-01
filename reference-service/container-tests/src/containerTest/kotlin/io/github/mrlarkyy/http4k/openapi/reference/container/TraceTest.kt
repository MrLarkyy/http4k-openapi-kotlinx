package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.app.RedactingSpanExporter
import io.github.mrlarkyy.http4k.openapi.reference.app.ReferenceApplication
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.CREATED
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

private const val NEW_ORDER =
    """{"customerId":"3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20",""" +
        """"lines":[{"sku":"PRIVATE-SKU","quantity":2,"unitPrice":{"minorUnits":987654321,"currency":"EUR"}}]}"""

// Customer id, sku, unit price and total of NEW_ORDER. Record keys are order and payment ids, which are not personal.
private val CUSTOMER_DATA = listOf("3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20", "PRIVATE-SKU", "987654321", "1975308642")
private const val PAID =
    """{"orderId":"00000000-0000-0000-0000-000000000001",""" +
        """"customerId":"00000000-0000-0000-0000-0000000000c1","totalMinor":100,""" +
        """"currency":"EUR","occurredAt":"2026-03-01T10:15:30Z"}"""
private const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
private const val CALLER_SPAN_ID = "00f067aa0ba902b7"
private val EVENT_TYPE = AttributeKey.stringKey("event.type")
private val EXCEPTION_TYPE = AttributeKey.stringKey("exception.type")
private val SQL_STATE = AttributeKey.stringKey("db.response.status_code")
private val TIMEOUT = Duration.ofSeconds(30)

class TraceTest {
    private val database = PostgresTestDatabase.create()
    private val topic = KafkaTestBroker.createTopic()
    private val exporter = InMemorySpanExporter.create()
    private val telemetry =
        OpenTelemetrySdk
            .builder()
            .setTracerProvider(
                SdkTracerProvider
                    .builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(RedactingSpanExporter(exporter)))
                    .build(),
            ).setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
            .build()
    private val client = JavaHttpClient()

    @AfterTest
    fun closeTelemetry() {
        telemetry.close()
    }

    @Test
    fun `a payment request is one trace through the database, kafka and the consumer`() {
        ReferenceApplication(applicationConfig(database, topic), telemetry).use { application ->
            val origin = "http://127.0.0.1:${application.port}"
            val placed =
                client(
                    Request(POST, "$origin/orders")
                        .header("Idempotency-Key", "place")
                        .header("Content-Type", "application/json")
                        .body(NEW_ORDER),
                )

            val paid =
                client(
                    Request(POST, "$origin${placed.header("Location")}/payment")
                        .header("Idempotency-Key", "pay")
                        .header("traceparent", "00-$TRACE_ID-$CALLER_SPAN_ID-01"),
                )

            assertEquals(CREATED, paid.status)
            // The consumer ignores the captured payment, so only the paid order has a consumer span.
            val trace =
                await { spans ->
                    spans
                        .filter { it.traceId == TRACE_ID }
                        .takeIf { it.ofKind(SpanKind.PRODUCER).size == 2 && it.ofKind(SpanKind.CONSUMER).size == 1 }
                }
            val server = trace.ofKind(SpanKind.SERVER).single()
            val producers = trace.ofKind(SpanKind.PRODUCER)
            val consumer = trace.ofKind(SpanKind.CONSUMER).single()
            val paidProducer = producers.single { it.attributes.get(EVENT_TYPE) == "order.paid.v1" }
            assertEquals(CALLER_SPAN_ID, server.parentSpanId)
            assertEquals(listOf(server.spanId, server.spanId), producers.map { it.parentSpanId })
            assertEquals(paidProducer.spanId, consumer.parentSpanId)
            // Database spans of the request and of the consumer, and none anywhere else.
            assertEquals(
                setOf(server.spanId, consumer.spanId),
                trace.ofKind(SpanKind.CLIENT).map { it.parentSpanId }.toSet(),
            )
            val exported = exporter.finishedSpanItems.flatMap { it.texts() }
            assertEquals(emptyList(), exported.filter { text -> CUSTOMER_DATA.any { it in text } })
        }
    }

    @Test
    fun `a failed database statement keeps its sql state and leaves its message out of the spans`() {
        ReferenceApplication(applicationConfig(database, topic), telemetry).use { application ->
            database.connection.use { connection ->
                connection.createStatement().use {
                    it.execute(
                        "create function reject_order() returns trigger language plpgsql " +
                            "as 'begin raise exception ''rejected REJECTED-VALUE''; end'",
                    )
                    it.execute("create trigger reject before insert on orders execute function reject_order()")
                }
            }

            val response =
                client(
                    Request(POST, "http://127.0.0.1:${application.port}/orders")
                        .header("Idempotency-Key", "rejected")
                        .header("Content-Type", "application/json")
                        .body(NEW_ORDER),
                )

            assertEquals(INTERNAL_SERVER_ERROR, response.status)
            val spans = await { spans -> spans.takeIf { it.ofKind(SpanKind.SERVER).isNotEmpty() } }
            val failed = spans.ofKind(SpanKind.CLIENT).single { it.status.statusCode == StatusCode.ERROR }
            val exception = failed.events.single { it.name == "exception" }
            assertEquals("org.postgresql.util.PSQLException", exception.attributes.get(EXCEPTION_TYPE))
            // PL/pgSQL raises P0001 unless told otherwise.
            assertEquals("P0001", exception.attributes.get(SQL_STATE))
            assertEquals(emptyList(), spans.flatMap { it.texts() }.filter { "REJECTED-VALUE" in it })
        }
    }

    // Everything of a span that can hold free text.
    private fun SpanData.texts(): List<String> =
        listOf(name, status.description) +
            attributes.asMap().values.map { it.toString() } +
            events.flatMap { event ->
                event.attributes
                    .asMap()
                    .values
                    .map { it.toString() } + event.name
            }

    @Test
    fun `a record with an invalid traceparent is processed in a new trace`() {
        ReferenceApplication(applicationConfig(database, topic), telemetry).use {
            KafkaTestBroker.send(topic, "order", "order.paid.v1", PAID, traceParent = "00-not-a-trace-01")

            val (consumer, children) =
                await { spans ->
                    spans.ofKind(SpanKind.CONSUMER).singleOrNull()?.let { consumer ->
                        consumer to spans.filter { it.parentSpanId == consumer.spanId }
                    }
                }

            assertEquals(false, consumer.parentSpanContext.isValid)
            assertNotEquals(TRACE_ID, consumer.traceId)
            assertEquals(setOf(SpanKind.CLIENT), children.map { it.kind }.toSet())
        }
    }

    @Test
    fun `a start that fails on a busy port leaves no relay or consumer running`() {
        ServerSocket().use { busy ->
            busy.bind(InetSocketAddress("127.0.0.1", 0))
            val config = applicationConfig(database, topic, httpPort = busy.localPort)

            assertFailsWith<IOException> { ReferenceApplication(config, telemetry) }
        }

        val running = Thread.getAllStackTraces().keys.map { it.name }
        assertEquals(emptyList(), running.filter { it == "outbox-relay" || it == "customer-spend-consumer" })
    }

    private fun List<SpanData>.ofKind(kind: SpanKind): List<SpanData> = filter { it.kind == kind }

    /** Polls the finished spans until [find] returns a value. */
    private fun <T : Any> await(find: (List<SpanData>) -> T?): T {
        val deadline = System.nanoTime() + TIMEOUT.toNanos()
        while (true) {
            find(exporter.finishedSpanItems)?.let { return it }
            check(System.nanoTime() < deadline) {
                "Spans after $TIMEOUT: ${exporter.finishedSpanItems.map { "${it.kind} ${it.name}" }}"
            }
            Thread.sleep(50)
        }
    }
}
