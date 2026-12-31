package io.github.mrlarkyy.http4k.openapi.reference.domain.order

/** The order [orderId] is in [status], which does not allow [action]. */
public class IllegalOrderTransitionException(
    public val orderId: OrderId,
    public val status: OrderStatus,
    public val action: OrderAction,
) : IllegalStateException("Order ${orderId.value} is $status and does not allow $action")
