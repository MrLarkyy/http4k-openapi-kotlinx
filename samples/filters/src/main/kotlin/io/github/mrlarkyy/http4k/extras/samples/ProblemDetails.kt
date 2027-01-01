package io.github.mrlarkyy.http4k.extras.samples

// snippet:start problem-details
import io.github.mrlarkyy.http4k.extras.problem.Problem
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import io.github.mrlarkyy.http4k.extras.problem.problemFor
import org.http4k.core.HttpHandler
import org.http4k.core.Status
import org.http4k.core.then

/** Answers a missing item with 404 and every unmapped exception with a 500 without details. */
fun withProblemDetails(handler: HttpHandler): HttpHandler =
    ProblemDetailsFilter(listOf(problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND) }))
        .then(handler)
// snippet:end problem-details
