package io.github.mrlarkyy.http4k.openapi.reference.domain.event

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import java.time.Instant
import java.util.UUID

/** [customerId] placed the order [orderId] over [total]. */
public data class OrderPlaced(
    val orderId: OrderId,
    val customerId: CustomerId,
    val total: Money,
    override val occurredAt: Instant,
) : DomainEvent {
    override val aggregateId: UUID
        get() = orderId.value
}
