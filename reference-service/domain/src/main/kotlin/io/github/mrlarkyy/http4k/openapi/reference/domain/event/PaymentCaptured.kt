package io.github.mrlarkyy.http4k.openapi.reference.domain.event

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.PaymentId
import java.time.Instant
import java.util.UUID

/** [amount] was captured for the order [orderId] by the payment [paymentId]. */
public data class PaymentCaptured(
    val paymentId: PaymentId,
    val orderId: OrderId,
    val amount: Money,
    override val occurredAt: Instant,
) : DomainEvent {
    override val aggregateId: UUID
        get() = orderId.value
}
