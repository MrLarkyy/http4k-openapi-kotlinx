package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class OutboxBacklogGaugeTest {
    private val reader = InMemoryMetricReader.create()
    private val telemetry =
        OpenTelemetrySdk
            .builder()
            .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(reader).build())
            .build()

    @Test
    fun `the backlog gauge skips a failed count and reports the next one until it is closed`() {
        val failure = IllegalStateException("secret query", SQLException("secret row", "08006"))
        val counts = ArrayDeque(listOf({ throw failure }, { 7 }))
        val gauge = outboxBacklogGauge(telemetry) { counts.removeFirst().invoke() }

        val (failed, log) = capturingOutput { exported() }
        val counted = exported()
        gauge.close()
        val closed = exported()

        assertEquals(emptyList(), failed)
        assertEquals(listOf("outbox.events.pending" to 7L), counted)
        assertEquals(emptyList(), closed)
        assertContains(log, "java.lang.IllegalStateException")
        assertContains(log, "java.sql.SQLException (SQL state 08006)")
        assertFalse("secret" in log, log)
    }

    private fun exported(): List<Pair<String, Long>> =
        reader.collectAllMetrics().flatMap { metric ->
            metric.longGaugeData.points.map { metric.name to it.value }
        }
}
