package io.github.mrlarkyy.http4k.extras.samples

// snippet:start idempotency
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.then

/**
 * Runs a request with an `Idempotency-Key` once per client.
 *
 * [principal] returns the identity that [authentication] established, never a header the caller chooses.
 */
fun withIdempotency(
    authentication: Filter,
    principal: (Request) -> String,
    handler: HttpHandler,
): HttpHandler =
    authentication
        .then(IdempotencyFilter(clientOf = principal))
        .then(handler)
// snippet:end idempotency
