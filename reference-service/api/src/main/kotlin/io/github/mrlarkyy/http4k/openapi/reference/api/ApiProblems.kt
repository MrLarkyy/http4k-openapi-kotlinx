package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.extras.problem.Problem
import io.github.mrlarkyy.http4k.extras.problem.ProblemMapper
import io.github.mrlarkyy.http4k.extras.problem.problemFor
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.IllegalOrderTransitionException
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.InvalidOrderException
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.OrderNotFoundException
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PaymentNotFoundException
import org.http4k.core.Status

// Only the service's own exceptions: an IllegalArgumentException from a corrupted row stays a 500.
internal val apiProblems: List<ProblemMapper> =
    listOf(
        problemFor<InvalidOrderException> { Problem(Status.UNPROCESSABLE_ENTITY, detail = it.message) },
        problemFor<OrderNotFoundException> { Problem(Status.NOT_FOUND, detail = it.message) },
        problemFor<PaymentNotFoundException> { Problem(Status.NOT_FOUND, detail = it.message) },
        problemFor<IllegalOrderTransitionException> { Problem(Status.CONFLICT, detail = it.message) },
    )
