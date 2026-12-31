package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.contract.ErrorResponseRenderer
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.lens.LensFailure

/**
 * Renders the errors of an http4k `contract { }` as `application/problem+json`, the same way [ProblemDetailsFilter]
 * does.
 *
 * ```kotlin
 * contract {
 *     renderer = OpenApi3(apiInfo, json, errorResponseRenderer = ProblemErrorResponseRenderer())
 * }
 * ```
 *
 * Needs `org.http4k:http4k-api-openapi` on the classpath of the application; this library does not bring it.
 *
 * Limits: http4k answers an unsupported content type in a contract with its own empty 415, also when a response lens
 * with content negotiation raised it, and [ProblemMapper]s do not apply here because there is no request. For the same
 * reason every failed form field is answered with 400, also when the handler read the form of an upstream response and
 * when [ProblemDetailsFilter] wraps the contract: catch such a failure in the handler.
 */
public class ProblemErrorResponseRenderer : ErrorResponseRenderer {
    override fun badRequest(lensFailure: LensFailure): Response =
        (lensFailure.toClientProblem() ?: Problem(Status.INTERNAL_SERVER_ERROR)).toResponse()

    override fun notFound(): Response = Problem(Status.NOT_FOUND).toResponse()
}
