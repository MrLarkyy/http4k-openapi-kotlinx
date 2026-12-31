package io.github.mrlarkyy.http4k.openapi.reference.app

import com.sun.net.httpserver.HttpServer
import io.opentelemetry.api.trace.StatusCode
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class TelemetryTest {
    @Test
    fun `the environment of runLocal exports traces and metrics to the collector over OTLP HTTP`() {
        val received = ConcurrentHashMap.newKeySet<String>()
        val collector = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        collector.createContext("/") { exchange ->
            received.add(exchange.requestURI.path)
            exchange.requestBody.readAllBytes()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        collector.start()
        // The file runLocal reads; only the collector's port differs, the stand-in has a free one.
        val environment = Properties().apply { File("../local/run-local.properties").reader().use(::load) }
        val endpoint = URI(environment.getProperty("OTEL_EXPORTER_OTLP_ENDPOINT"))
        environment.setProperty("OTEL_EXPORTER_OTLP_ENDPOINT", "${endpoint.scheme}://127.0.0.1:${collector.address.port}")
        // The SDK reads an OTEL_* variable and the system property of the same name alike.
        val properties =
            environment
                .stringPropertyNames()
                .filter { it.startsWith("OTEL_") }
                .associate { it.lowercase().replace('_', '.') to environment.getProperty(it) }
        properties.forEach(System::setProperty)

        try {
            openTelemetrySdk().use { telemetry ->
                telemetry
                    .getTracer("test")
                    .spanBuilder("span")
                    .startSpan()
                    .end()
                telemetry
                    .getMeter("test")
                    .counterBuilder("requests")
                    .build()
                    .add(1)
            }
        } finally {
            properties.keys.forEach(System::clearProperty)
            collector.stop(0)
        }

        assertEquals(setOf("/v1/traces", "/v1/metrics"), received.toSet())
    }

    @Test
    fun `an exception recorded on a span is exported without its message`() {
        val exported = ByteArrayOutputStream()
        val collector = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        collector.createContext("/") { exchange ->
            exchange.requestBody.copyTo(exported)
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        collector.start()
        val properties =
            mapOf(
                "otel.exporter.otlp.endpoint" to "http://127.0.0.1:${collector.address.port}",
                "otel.exporter.otlp.protocol" to "http/protobuf",
                "otel.metrics.exporter" to "none",
            )
        properties.forEach(System::setProperty)

        try {
            openTelemetrySdk().use { telemetry ->
                val span = telemetry.getTracer("test").spanBuilder("span").startSpan()
                span.recordException(IllegalStateException("PRIVATE-VALUE"))
                span.setStatus(StatusCode.ERROR, "PRIVATE-DESCRIPTION")
                span.end()
            }
        } finally {
            properties.keys.forEach(System::clearProperty)
            collector.stop(0)
        }

        // The strings of an uncompressed protobuf message are readable in its bytes.
        val bytes = exported.toString(Charsets.ISO_8859_1)
        assertContains(bytes, "java.lang.IllegalStateException")
        assertFalse("PRIVATE-" in bytes)
    }

    @Test
    fun `an invalid telemetry variable appears in no output or exception`() {
        val invalid =
            listOf(
                "otel.exporter.otlp.headers" to "Bearer s3cret-marker",
                "otel.exporter.otlp.headers" to "x-api-key=s3cret-marker%zz",
                "otel.exporter.otlp.headers" to "x-api-key=s3cret-marker%0A",
                "otel.exporter.otlp.headers" to "x-api-key=s3cret-marker%C3%A9",
                "otel.exporter.otlp.headers" to "Bearer s3cret-marker==",
                "otel.exporter.otlp.traces.headers" to "x-api-key=s3cret-marker%0A",
                "otel.exporter.otlp.metrics.headers" to "x-api-key=s3cret-marker%0A",
                "otel.exporter.otlp.endpoint" to "collector:s3cret-marker",
            )

        val (failures, output) = capturingOutput { invalid.map { (name, value) -> telemetryFailure(name, value) } }

        assertFalse("s3cret-marker" in output)
        assertFalse("s3cret-marker" in failures.joinToString("\n") { it.stackTraceToString() })
    }

    private fun telemetryFailure(
        property: String,
        value: String,
    ): IllegalArgumentException {
        System.setProperty(property, value)
        return try {
            assertFailsWith<IllegalArgumentException> { openTelemetrySdk().close() }
        } finally {
            System.clearProperty(property)
        }
    }
}
