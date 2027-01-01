package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import org.http4k.contract.ContractRoute
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Body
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
import org.http4k.core.Status.Companion.UNSUPPORTED_MEDIA_TYPE
import org.http4k.core.with
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.lens.ContentNegotiation

private val newOrderBody =
    Body.auto<NewOrderDto>(contentNegotiation = ContentNegotiation.StrictNoDirective).toLens()

internal fun orderRoutes(
    placeOrder: PlaceOrder,
    findOrder: FindOrder,
    cancelOrder: CancelOrder,
): List<ContractRoute> = listOf(placeRoute(placeOrder), findRoute(findOrder), cancelRoute(cancelOrder))

private fun placeRoute(placeOrder: PlaceOrder): ContractRoute =
    "/orders" meta {
        operationId = "placeOrder"
        summary = "Place an order"
        description = "Places a new order of 1 to 100 lines in one currency."
        tags += ordersTag
        headers += idempotencyKeyHeader
        receiving(newOrderBody to exampleNewOrder)
        returning(CREATED, orderBody to exampleOrder(OrderStatusDto.PLACED))
        returningProblem(BAD_REQUEST, "The body or the Idempotency-Key header is missing or malformed")
        returningProblem(CONFLICT, "A request with this Idempotency-Key is still running")
        returningProblem(REQUEST_ENTITY_TOO_LARGE, "The body is larger than 64 KiB")
        returningProblem(UNSUPPORTED_MEDIA_TYPE, "The body is not application/json")
        returningProblem(UNPROCESSABLE_ENTITY, "The order is invalid, or the Idempotency-Key was used for another request")
        returningProblem(SERVICE_UNAVAILABLE, "Too many requests are running")
    } bindContract POST to { request: Request ->
        val order = newOrderBody(request)
        val placed = placeOrder(order.toCustomerId(), order.toLines())
        Response(CREATED)
            .header("Location", "/orders/${placed.id.value}")
            .with(orderBody of placed.toDto())
    }

private fun findRoute(findOrder: FindOrder): ContractRoute =
    "/orders" / orderIdPath meta {
        operationId = "findOrder"
        summary = "Read an order"
        description = "Returns the order as it is now."
        tags += ordersTag
        returning(OK, orderBody to exampleOrder(OrderStatusDto.PLACED))
        returningProblem(NOT_FOUND, "There is no such order")
    } bindContract GET to { id ->
        { _: Request -> Response(OK).with(orderBody of findOrder(OrderId(id)).toDto()) }
    }

private fun cancelRoute(cancelOrder: CancelOrder): ContractRoute =
    "/orders" / orderIdPath / "cancellation" meta {
        operationId = "cancelOrder"
        summary = "Cancel an order"
        description = "Cancels an order that is placed and not yet paid."
        tags += ordersTag
        headers += idempotencyKeyHeader
        returning(OK, orderBody to exampleOrder(OrderStatusDto.CANCELLED))
        returningProblem(BAD_REQUEST, "The Idempotency-Key header is missing or malformed")
        returningProblem(NOT_FOUND, "There is no such order")
        returningProblem(CONFLICT, "The order is not placed, or a request with this Idempotency-Key is still running")
        returningProblem(REQUEST_ENTITY_TOO_LARGE, "The body is larger than 64 KiB")
        returningProblem(UNPROCESSABLE_ENTITY, "The Idempotency-Key was used for another request")
        returningProblem(SERVICE_UNAVAILABLE, "Too many requests are running")
    } bindContract POST to { id, _ ->
        { _: Request -> Response(OK).with(orderBody of cancelOrder(OrderId(id)).toDto()) }
    }
