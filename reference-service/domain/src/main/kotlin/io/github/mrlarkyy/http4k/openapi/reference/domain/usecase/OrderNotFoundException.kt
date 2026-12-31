package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId

/** There is no order [orderId]. */
public class OrderNotFoundException(
    public val orderId: OrderId,
) : NoSuchElementException("Order ${orderId.value} does not exist")
