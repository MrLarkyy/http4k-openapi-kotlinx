package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.lens.LensFailure

/**
 * Turns exceptions thrown by the wrapped handler into `application/problem+json` responses (RFC 9457).
 *
 * The first of [mappers] that returns a problem wins. Otherwise a failed request lens becomes a 400 (415 for an
 * unsupported content type) naming the offending parameters, and everything else, including a lens failure on a
 * response, the configuration or another source than the request, a 500 without any detail. Errors that are not an
 * [Exception] propagate.
 *
 * A failed content negotiation only tells the content type it got, so it is the client's when that equals the content
 * type of the request as this filter sees it. A response lens that rejects a response of the same content type as the
 * request, or one where both have none, is therefore also answered with 415. A filter between this one and the handler
 * that changes the content type of the request turns the client's 415 into a 500.
 *
 * ```kotlin
 * val app = ProblemDetailsFilter(listOf(problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND) }))
 *     .then(handler)
 * ```
 *
 * @param mappers custom exception mappings, tried in order; a mapper that throws results in a plain 500
 * @param onUnhandled receives every exception answered with a plain 500; by default it is logged through
 * [System.Logger]
 */
public class ProblemDetailsFilter(
    mappers: List<ProblemMapper> = emptyList(),
    private val onUnhandled: (Request, Exception) -> Unit = ::logUnhandled,
) : Filter {
    private val mappers = mappers.toList()

    override fun invoke(next: HttpHandler): HttpHandler =
        { request ->
            try {
                next(request)
            } catch (error: Exception) {
                respond(request, error)
            }
        }

    private fun respond(
        request: Request,
        error: Exception,
    ): Response {
        val problem =
            try {
                mappers.firstNotNullOfOrNull { it.map(request, error) }
                    ?: (error as? LensFailure)?.toClientProblem(request)
            } catch (mapperFailure: Exception) {
                if (mapperFailure !== error) error.addSuppressed(mapperFailure)
                null
            }
        if (problem != null) return problem.toResponse()

        report(request, error)
        return Problem(Status.INTERNAL_SERVER_ERROR).toResponse()
    }

    private fun report(
        request: Request,
        error: Exception,
    ) {
        try {
            onUnhandled(request, error)
        } catch (hookFailure: Exception) {
            logger.log(System.Logger.Level.ERROR, "The onUnhandled hook of ProblemDetailsFilter failed", hookFailure)
        }
    }
}

private val logger: System.Logger = System.getLogger(ProblemDetailsFilter::class.java.name)

private fun logUnhandled(
    request: Request,
    error: Exception,
) {
    // Method and path only: the query and headers can carry secrets.
    logger.log(System.Logger.Level.ERROR, "Unhandled exception in ${request.method} ${request.uri.path}", error)
}
