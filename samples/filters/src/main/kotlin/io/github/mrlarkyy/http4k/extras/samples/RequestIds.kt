package io.github.mrlarkyy.http4k.extras.samples

// snippet:start request-ids
import io.github.mrlarkyy.http4k.extras.requestid.RequestIdPropagation
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.then

/** An app that calls [inventory] with the `X-Request-Id` of the request it is serving. */
fun withRequestIds(inventory: HttpHandler): HttpHandler {
    // Server and client have to come from the same instance.
    val requestIds = RequestIdPropagation()
    val outgoing = requestIds.client.then(inventory)
    return requestIds.server.then { outgoing(Request(Method.GET, "http://inventory/items")) }
}
// snippet:end request-ids
