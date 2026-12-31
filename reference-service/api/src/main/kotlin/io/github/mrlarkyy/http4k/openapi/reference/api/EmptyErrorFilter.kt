package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.extras.problem.Problem
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Response

/** Gives an error without a body, such as the contract's own 415, problem details and keeps its other headers. */
internal object EmptyErrorFilter : Filter {
    override fun invoke(next: HttpHandler): HttpHandler = { request -> withProblem(next(request)) }

    private fun withProblem(response: Response): Response {
        val error = response.status.clientError || response.status.serverError
        if (!error || response.body.length != 0L) return response
        val problem = Problem(response.status).toResponse()
        return response
            .replaceHeader("content-type", problem.header("content-type"))
            .removeHeader("content-length")
            .body(problem.body)
    }
}
