package io.github.mrlarkyy.http4k.openapi.reference.api

import org.http4k.contract.RouteMetaDsl
import org.http4k.contract.Tag
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.Status
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.lens.Header
import org.http4k.lens.Path
import org.http4k.lens.uuid

internal val ordersTag = Tag("orders", "Placing, reading and cancelling orders")
internal val paymentsTag = Tag("payments", "Paying orders")

internal val orderIdPath = Path.uuid().of("orderId", "Identifier of the order")

internal val idempotencyKeyHeader =
    Header.required("Idempotency-Key", "Repeating a request with the same key runs it once")

internal val orderBody = Body.auto<OrderDto>().toLens()
internal val paymentBody = Body.auto<PaymentDto>().toLens()
private val problemBody = Body.auto<ProblemDto>(contentType = ContentType("application/problem+json")).toLens()

private val examplePrice = MoneyDto(1250, "EUR")
internal val exampleLine = OrderLineDto("SKU-1", 2, examplePrice)
private const val EXAMPLE_ORDER_ID = "7f1f4a52-6f0e-4d1c-9a51-0a4f6f1f2b10"
private const val EXAMPLE_CUSTOMER_ID = "3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20"

internal val exampleNewOrder = NewOrderDto(EXAMPLE_CUSTOMER_ID, listOf(exampleLine))

internal fun exampleOrder(status: OrderStatusDto): OrderDto =
    OrderDto(EXAMPLE_ORDER_ID, EXAMPLE_CUSTOMER_ID, listOf(exampleLine), MoneyDto(2500, "EUR"), status)

internal val examplePayment =
    PaymentDto(
        "b5a0c3d4-1e2f-4a6b-8c9d-0e1f2a3b4c5d",
        EXAMPLE_ORDER_ID,
        MoneyDto(2500, "EUR"),
        "2026-01-15T10:30:00Z",
    )

internal fun RouteMetaDsl.returningProblem(
    status: Status,
    detail: String,
) {
    returning(status, problemBody to ProblemDto("about:blank", status.description, status.code, detail))
}
