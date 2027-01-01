package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals

class OutboxBacklogGaugeTest {
    private val reader = InMemoryMetricReader.create()
    private val telemetry =
        OpenTelemetrySdk
            .builder()
            .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(reader).build())
            .build()

    @Test
    fun `the backlog gauge skips a failed count and reports the next one until it is closed`() {
        val counts = ArrayDeque(listOf({ throw SQLException("no connection") }, { 7 }))
        val gauge = outboxBacklogGauge(telemetry) { counts.removeFirst().invoke() }

        val failed = exported()
        val counted = exported()
        gauge.close()
        val closed = exported()

        assertEquals(emptyList(), failed)
        assertEquals(listOf("outbox.events.pending" to 7L), counted)
        assertEquals(emptyList(), closed)
    }

    private fun exported(): List<Pair<String, Long>> =
        reader.collectAllMetrics().flatMap { metric ->
            metric.longGaugeData.points.map { metric.name to it.value }
        }
}
