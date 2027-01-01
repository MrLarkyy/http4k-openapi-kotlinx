package io.github.mrlarkyy.http4k.openapi.reference.api

import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import org.http4k.core.Method.GET
import org.http4k.core.Request
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ORDER_ID = "00000000-0000-0000-0000-000000000009"
private const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"

class ApiTelemetryTest {
    private val spans = InMemorySpanExporter.create()
    private val metrics = InMemoryMetricReader.create()
    private val api =
        InMemoryPorts().api(
            OpenTelemetrySdk
                .builder()
                .setTracerProvider(SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build())
                .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(metrics).build())
                .build(),
        )

    private fun get(path: String) =
        api(
            Request(GET, path)
                .header("traceparent", "00-$TRACE_ID-00f067aa0ba902b7-01")
                .header("tracestate", "user=alice@example.com")
                .header("User-Agent", "agent-marker")
                .header("X-Forwarded-For", "203.0.113.7"),
        )

    private fun durationSeries(): List<Map<String, String>> =
        metrics
            .collectAllMetrics()
            .single { it.name == "http.server.request.duration" }
            .histogramData
            .points
            .map { asStrings(it.attributes) }

    private fun asStrings(attributes: Attributes): Map<String, String> =
        attributes
            .asMap()
            .entries
            .associate { (key, value) -> key.key to value.toString() }

    @Test
    fun `a request is traced and measured by its route template without client details`() {
        get("/orders/$ORDER_ID")

        val span = spans.finishedSpanItems.single()
        assertEquals("GET /orders/{orderId}", span.name)
        assertEquals(TRACE_ID, span.traceId)
        assertEquals(emptyMap(), span.spanContext.traceState.asMap())
        assertEquals(
            mapOf(
                "http.request.method" to "GET",
                "http.route" to "/orders/{orderId}",
                "http.response.status_code" to "404",
            ),
            asStrings(span.attributes),
        )
        val series = durationSeries().single()
        assertEquals("/orders/{orderId}", series["http.route"])
        assertEquals("404", series["http.response.status_code"])
        val leaked = series.values.filter { ORDER_ID in it || "agent-marker" in it || "203.0.113.7" in it }
        assertEquals(emptyList(), leaked)
    }

    @Test
    fun `unknown paths share one unmapped series`() {
        get("/unknown/one")
        get("/unknown/two")

        assertEquals(listOf("GET", "GET"), spans.finishedSpanItems.map { it.name })
        assertEquals(listOf("UNMAPPED"), durationSeries().map { it["http.route"] })
    }
}
