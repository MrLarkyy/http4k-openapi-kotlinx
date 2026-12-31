package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk

/**
 * The SDK as the `OTEL_*` variables configure it, exporting over OTLP by default, with exception messages removed
 * from all spans by [RedactingSpanExporter]. It is not set as the global one, and the caller closes it, which flushes
 * it.
 */
internal fun openTelemetrySdk(): OpenTelemetrySdk =
    AutoConfiguredOpenTelemetrySdk
        .builder()
        // The application closes the SDK after everything that records into it.
        .disableShutdownHook()
        // Logs go to stdout only.
        .addPropertiesSupplier { mapOf("otel.service.name" to "reference-service", "otel.logs.exporter" to "none") }
        .addSpanExporterCustomizer { exporter, _ -> RedactingSpanExporter(exporter) }
        .build()
        .openTelemetrySdk
