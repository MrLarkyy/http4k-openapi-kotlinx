package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties
import io.opentelemetry.sdk.autoconfigure.spi.ConfigurationException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

private val HEADER_PROPERTIES =
    listOf(
        "otel.exporter.otlp.headers",
        "otel.exporter.otlp.traces.headers",
        "otel.exporter.otlp.metrics.headers",
        "otel.exporter.otlp.logs.headers",
    )

// Logs are not exported by default, but `OTEL_LOGS_EXPORTER` can turn that on.
private val ENDPOINT_PROPERTIES =
    listOf(
        "otel.exporter.otlp.endpoint",
        "otel.exporter.otlp.traces.endpoint",
        "otel.exporter.otlp.metrics.endpoint",
        "otel.exporter.otlp.logs.endpoint",
    )
private val HEADER_NAME = Regex("""[A-Za-z0-9!#$%&'*+.^_`|~-]+""")
private val HEADER_VALUE = Regex("""[ -~]*""")

/**
 * The SDK as the `OTEL_*` variables configure it, exporting over OTLP by default, with exception messages removed
 * from all spans by [RedactingSpanExporter]. It is not set as the global one, and the caller closes it, which flushes
 * it.
 *
 * @throws IllegalArgumentException without the value or the cause, if a variable is invalid
 */
internal fun openTelemetrySdk(): OpenTelemetrySdk =
    try {
        AutoConfiguredOpenTelemetrySdk
            .builder()
            // The application closes the SDK after everything that records into it.
            .disableShutdownHook()
            // Logs go to stdout only.
            .addPropertiesSupplier { mapOf("otel.service.name" to "reference-service", "otel.logs.exporter" to "none") }
            .addPropertiesCustomizer { config ->
                requireSendableHeaders(config)
                requirePlainEndpoints(config)
                emptyMap()
            }.addSpanExporterCustomizer { exporter, _ -> RedactingSpanExporter(exporter) }
            .build()
            .openTelemetrySdk
    } catch (_: ConfigurationException) {
        // The SDK quotes the value, which can be the credentials of the collector.
        throw IllegalArgumentException(
            "An OTEL_* environment variable is invalid. Endpoints must be http or https URLs, headers a list of " +
                "name=value with percent-encoded values of printable ASCII",
        )
    }

// The exporter accepts any header, then logs the value of one it cannot send with every export.
private fun requireSendableHeaders(config: ConfigProperties) {
    val sendable =
        HEADER_PROPERTIES.flatMap { config.getMap(it).entries }.all { (name, value) ->
            HEADER_NAME.matches(name) && HEADER_VALUE.matches(decoded(value))
        }
    if (!sendable) throw ConfigurationException("Invalid OTLP headers")
}

// The SDK accepts user info, then logs the whole endpoint if its port does not fit the protocol.
private fun requirePlainEndpoints(config: ConfigProperties) {
    if (!ENDPOINT_PROPERTIES.mapNotNull(config::getString).all(::isPlain)) {
        throw ConfigurationException("Invalid OTLP endpoint")
    }
}

private fun isPlain(endpoint: String): Boolean {
    // An unencoded slash in a password moves the '@' out of the authority, so any '@' counts as user info.
    if ('@' in endpoint) return false
    return try {
        val uri = URI(endpoint)
        uri.rawQuery == null && uri.rawFragment == null
    } catch (_: URISyntaxException) {
        false
    }
}

private fun decoded(value: String): String =
    try {
        URLDecoder.decode(value, Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        throw ConfigurationException("Invalid escape in OTLP headers")
    }
