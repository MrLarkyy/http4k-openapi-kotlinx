package io.github.mrlarkyy.http4k.extras.samples

// snippet:start filter-stack
import io.github.mrlarkyy.http4k.extras.conditional.ConditionalRequestFilter
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import io.github.mrlarkyy.http4k.extras.requestid.RequestIdPropagation
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.etag.ETag
import org.http4k.core.then

/** All filters in the recommended order, the first one outermost. */
fun filterStack(
    authentication: Filter,
    principal: (Request) -> String,
    currentETag: (Request) -> ETag?,
    handler: HttpHandler,
): HttpHandler =
    RequestIdPropagation()
        .server
        .then(ProblemDetailsFilter())
        .then(authentication)
        .then(IdempotencyFilter(clientOf = principal))
        .then(ConditionalRequestFilter(currentETag))
        .then(handler)
// snippet:end filter-stack
