package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import org.apache.kafka.common.header.internals.RecordHeaders
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"

class KafkaTracingTest {
    private val spans = InMemorySpanExporter.create()
    private val tracing =
        KafkaTracing(
            OpenTelemetrySdk
                .builder()
                .setTracerProvider(SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build())
                .build(),
            "orders",
        )

    @Test
    fun `the tracestate of a record never reaches the consumer span`() {
        val headers =
            RecordHeaders()
                .add("traceparent", "00-$TRACE_ID-00f067aa0ba902b7-01".encodeToByteArray())
                .add("tracestate", "user=alice@example.com".encodeToByteArray())

        tracing.process(headers, 0, null) {}

        val span = spans.finishedSpanItems.single()
        assertEquals(TRACE_ID, span.traceId)
        assertEquals(emptyMap(), span.spanContext.traceState.asMap())
    }

    @Test
    fun `an invalid stored trace parent starts a new trace for the published record`() {
        val headers = RecordHeaders()

        tracing.startPublish("00-not-a-trace-01", "order.paid.v1", headers).end()

        val span = spans.finishedSpanItems.single()
        assertEquals(false, span.parentSpanContext.isValid)
        // Without the flags: the SDK also marks a trace id as random there.
        assertEquals(
            "00-${span.traceId}-${span.spanId}",
            headers
                .lastHeader("traceparent")
                .value()
                .decodeToString()
                .substringBeforeLast('-'),
        )
    }
}
