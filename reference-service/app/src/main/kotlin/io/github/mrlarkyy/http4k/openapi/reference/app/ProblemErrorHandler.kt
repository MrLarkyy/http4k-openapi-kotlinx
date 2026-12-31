package io.github.mrlarkyy.http4k.openapi.reference.app

import org.eclipse.jetty.http.HttpHeader
import org.eclipse.jetty.http.HttpStatus
import org.eclipse.jetty.io.Content
import org.eclipse.jetty.server.Request
import org.eclipse.jetty.server.Response
import org.eclipse.jetty.util.Callback
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import java.util.UUID

/**
 * Answers what Jetty refuses before the application sees it, such as a malformed URI or oversized headers. Nothing of
 * the request is echoed or logged.
 */
internal class ProblemErrorHandler : Request.Handler {
    private val log = LoggerFactory.getLogger(ProblemErrorHandler::class.java)

    override fun handle(
        request: Request,
        response: Response,
        callback: Callback,
    ): Boolean {
        val status = response.status
        // A new id: the headers of such a request may not have been read.
        val requestId = UUID.randomUUID().toString()
        response.headers.put("X-Request-Id", requestId)
        response.headers.put(HttpHeader.CONTENT_TYPE, "application/problem+json")
        MDC.putCloseable("requestId", requestId).use { log.info("The server refused a request with status {}", status) }
        // The reason phrases are constants of Jetty that need no escaping.
        val title = HttpStatus.getMessage(status)
        Content.Sink.write(response, true, """{"type":"about:blank","title":"$title","status":$status}""", callback)
        return true
    }
}
