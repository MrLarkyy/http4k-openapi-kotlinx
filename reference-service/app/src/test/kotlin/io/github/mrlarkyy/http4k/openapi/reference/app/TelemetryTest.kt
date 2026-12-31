package io.github.mrlarkyy.http4k.openapi.reference.app

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
