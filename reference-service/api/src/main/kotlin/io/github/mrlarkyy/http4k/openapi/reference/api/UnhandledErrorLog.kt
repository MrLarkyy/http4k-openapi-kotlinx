package io.github.mrlarkyy.http4k.openapi.reference.api

import io.opentelemetry.api.trace.Span
import org.http4k.core.Request
import org.slf4j.LoggerFactory

/**
 * Reports an exception that was answered with a plain 500. Messages can quote personal data, so only the classes of the
 * causes and the stack frames are kept.
 */
internal object UnhandledErrorLog : (Request, Exception) -> Unit {
    private const val MAX_CAUSES = 5
    private val log = LoggerFactory.getLogger(UnhandledErrorLog::class.java)

    override fun invoke(
        request: Request,
        error: Exception,
    ) {
        Span.current().setAttribute("error.type", error.javaClass.name)
        val trace =
            generateSequence<Throwable>(error) { it.cause }
                .take(MAX_CAUSES)
                .joinToString("\ncaused by ") { cause ->
                    cause.javaClass.name + cause.stackTrace.joinToString("") { "\n\tat $it" }
                }
        log
            .atError()
            .addKeyValue("method", request.method.name)
            .addKeyValue("route", routeTemplate(request) ?: "UNMAPPED")
            .addKeyValue("error", error.javaClass.name)
            .log("unhandled exception: {}", trace)
    }
}
