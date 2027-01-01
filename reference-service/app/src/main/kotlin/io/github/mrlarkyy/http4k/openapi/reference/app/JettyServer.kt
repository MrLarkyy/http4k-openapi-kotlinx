package io.github.mrlarkyy.http4k.openapi.reference.app

import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.http4k.core.HttpHandler
import org.http4k.server.Http4kServer
import org.http4k.server.Jetty
import org.http4k.server.asServer

/**
 * [handler] on Jetty at [host] and [port], not yet started. What http4k or Jetty would answer on their own, before
 * any filter of [handler], gets a request id, a problem body and a log line too.
 */
internal fun jettyServer(
    handler: HttpHandler,
    host: String,
    port: Int,
): Http4kServer {
    val jetty = Server()
    jetty.errorHandler = ProblemErrorHandler()
    jetty.addConnector(
        ServerConnector(jetty).apply {
            this.host = host
            this.port = port
        },
    )
    val server = handler.asServer(Jetty(port, jetty))
    // After asServer, which sets the handler of http4k.
    jetty.insertHandler(UnknownMethodHandler())
    return server
}
