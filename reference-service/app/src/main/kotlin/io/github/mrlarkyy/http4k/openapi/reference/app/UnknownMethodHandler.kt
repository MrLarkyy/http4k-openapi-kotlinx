package io.github.mrlarkyy.http4k.openapi.reference.app

import org.eclipse.jetty.server.Handler
import org.eclipse.jetty.server.Request
import org.eclipse.jetty.server.Response
import org.eclipse.jetty.util.Callback
import org.http4k.core.Method

/**
 * Passes a request with a method http4k does not know on as `PURGE`, which no route has, so the application answers it
 * like any other wrong method. http4k would answer it with a bare 501 before the first filter. The request log and the
 * telemetry name such a request `PURGE`.
 */
internal class UnknownMethodHandler : Handler.Wrapper() {
    override fun handle(
        request: Request,
        response: Response,
        callback: Callback,
    ): Boolean = super.handle(if (request.method in KNOWN_METHODS) request else Unrouted(request), response, callback)

    private class Unrouted(
        request: Request,
    ) : Request.Wrapper(request) {
        override fun getMethod(): String = Method.PURGE.name
    }

    private companion object {
        val KNOWN_METHODS = Method.entries.map { it.name }.toSet()
    }
}
