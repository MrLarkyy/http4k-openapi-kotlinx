package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.api.OpenTelemetry
import org.slf4j.LoggerFactory

/**
 * Reports what [pending] returns as the gauge `outbox.events.pending`, asked at every metric export until the
 * result is closed. A failing [pending] leaves the gauge out of that export.
 */
internal fun outboxBacklogGauge(
    openTelemetry: OpenTelemetry,
    pending: () -> Int,
): AutoCloseable {
    val log = LoggerFactory.getLogger("io.github.mrlarkyy.http4k.openapi.reference.app.OutboxBacklogGauge")
    return openTelemetry
        .getMeter("io.github.mrlarkyy.http4k.openapi.reference.app")
        .gaugeBuilder("outbox.events.pending")
        .setDescription("Events of the outbox that are not published yet.")
        .setUnit("{event}")
        .ofLongs()
        .buildWithCallback { measurement ->
            try {
                measurement.record(pending().toLong())
            } catch (e: Exception) {
                // The class only: the message of a database failure can quote a value.
                log.warn("Counting the pending outbox events failed: {}", e.javaClass.name)
            }
        }
}
