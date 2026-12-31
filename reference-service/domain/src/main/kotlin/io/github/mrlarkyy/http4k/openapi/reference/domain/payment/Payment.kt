package io.github.mrlarkyy.http4k.openapi.reference.domain.payment

import io.github.mrlarkyy.http4k.openapi.reference.domain.Transition
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.PaymentCaptured
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderStatus
import java.time.Instant

/** Money captured for an order. */
public data class Payment(
    val id: PaymentId,
    val orderId: OrderId,
    val amount: Money,
    val capturedAt: Instant,
) {
    public companion object {
        /** Captures the total of [order], which must already be [OrderStatus.PAID]. */
        public fun capture(
            id: PaymentId,
            order: Order,
            at: Instant,
        ): Transition<Payment> {
            require(order.status == OrderStatus.PAID) {
                "Payment ${id.value} needs a paid order, order ${order.id.value} is ${order.status}"
            }
            val payment = Payment(id, order.id, order.total, at)
            return Transition(payment, listOf(PaymentCaptured(id, order.id, order.total, at)))
        }
    }
}
