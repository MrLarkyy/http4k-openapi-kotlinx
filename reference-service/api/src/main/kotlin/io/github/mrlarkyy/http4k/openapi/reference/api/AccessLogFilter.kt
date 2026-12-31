package io.github.mrlarkyy.http4k.openapi.reference.api

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import java.time.Duration

private const val REQUEST_ID = "requestId"

/**
 * Logs one line per request and keeps the request id in the MDC while it is handled. It goes inside
 * `RequestIdPropagation`, which sets the header.
 */
internal object AccessLogFilter : Filter {
    private val log = LoggerFactory.getLogger(AccessLogFilter::class.java)

    override fun invoke(next: HttpHandler): HttpHandler =
        { request ->
            val previous = MDC.get(REQUEST_ID)
            MDC.put(REQUEST_ID, request.header("X-Request-Id"))
            val start = System.nanoTime()
            var status = 500
            try {
                next(request).also { status = it.status.code }
            } finally {
                log
                    .atInfo()
                    .addKeyValue("method", request.method.name)
                    .addKeyValue("route", routeTemplate(request) ?: "UNMAPPED")
                    .addKeyValue("status", status)
                    .addKeyValue("durationMs", Duration.ofNanos(System.nanoTime() - start).toMillis())
                    .log("request handled")
                if (previous == null) MDC.remove(REQUEST_ID) else MDC.put(REQUEST_ID, previous)
            }
        }
}
