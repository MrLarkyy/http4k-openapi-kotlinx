package io.github.mrlarkyy.http4k.openapi.reference.app

import org.slf4j.LoggerFactory
import org.slf4j.bridge.SLF4JBridgeHandler
import kotlin.system.exitProcess

/** Runs the service as the environment configures it until the process is asked to stop. */
internal fun main() {
    // What logs through java.util.logging or System.Logger ends up in the same JSON output.
    SLF4JBridgeHandler.removeHandlersForRootLogger()
    SLF4JBridgeHandler.install()
    val log = LoggerFactory.getLogger("io.github.mrlarkyy.http4k.openapi.reference.app.Main")
    try {
        val config = AppConfig.fromEnvironment(System.getenv())
        val telemetry = openTelemetrySdk()
        val application =
            // Closing flushes the spans of the failed start.
            runCatching { ReferenceApplication(config, telemetry) }.onFailure { telemetry.close() }.getOrThrow()
        Runtime.getRuntime().addShutdownHook(
            Thread {
                application.close()
                telemetry.close()
            },
        )
        log.info("Listening on port {}", application.port)
    } catch (e: Exception) {
        log.error("The service did not start", e)
        exitProcess(1)
    }
}
