package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import org.http4k.contract.ContractRoute
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.CONFLICT
import org.http4k.core.Status.Companion.CREATED
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.REQUEST_ENTITY_TOO_LARGE
import org.http4k.core.Status.Companion.SERVICE_UNAVAILABLE
import org.http4k.core.Status.Companion.UNPROCESSABLE_ENTITY
import org.http4k.core.with

internal fun paymentRoutes(
    payOrder: PayOrder,
    findPayment: FindPayment,
): List<ContractRoute> = listOf(payRoute(payOrder), findRoute(findPayment))

private fun payRoute(payOrder: PayOrder): ContractRoute =
    "/orders" / orderIdPath / "payment" meta {
        operationId = "payOrder"
        summary = "Pay an order"
        description = "Captures the total of a placed order."
        tags += paymentsTag
        headers += idempotencyKeyHeader
        returning(CREATED, paymentBody to examplePayment)
        returningProblem(BAD_REQUEST, "The Idempotency-Key header is missing or malformed")
        returningProblem(NOT_FOUND, "There is no such order")
        returningProblem(CONFLICT, "The order is not placed, or a request with this Idempotency-Key is still running")
        returningProblem(REQUEST_ENTITY_TOO_LARGE, "The body is larger than 64 KiB")
        returningProblem(UNPROCESSABLE_ENTITY, "The Idempotency-Key was used for another request")
        returningProblem(SERVICE_UNAVAILABLE, "Too many requests are running")
    } bindContract POST to { id, _ ->
        { _: Request ->
            Response(CREATED)
                .header("Location", "/orders/$id/payment")
                .with(paymentBody of payOrder(OrderId(id)).toDto())
        }
    }

private fun findRoute(findPayment: FindPayment): ContractRoute =
    "/orders" / orderIdPath / "payment" meta {
        operationId = "findPayment"
        summary = "Read the payment of an order"
        description = "Returns the captured payment of a paid order."
        tags += paymentsTag
        returning(OK, paymentBody to examplePayment)
        returningProblem(NOT_FOUND, "There is no such order, or it has no payment")
    } bindContract GET to { id, _ ->
        { _: Request -> Response(OK).with(paymentBody of findPayment(OrderId(id)).toDto()) }
    }
