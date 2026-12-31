package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId

/** The order [orderId] has no payment. */
public class PaymentNotFoundException(
    public val orderId: OrderId,
) : NoSuchElementException("Order ${orderId.value} has no payment")
