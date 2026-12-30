package io.github.mrlarkyy.http4k.openapi.reference.domain.event

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import java.time.Instant
import java.util.UUID

/** The order [orderId] was cancelled. */
public data class OrderCancelled(
    val orderId: OrderId,
    override val occurredAt: Instant,
) : DomainEvent {
    override val aggregateId: UUID
        get() = orderId.value
}
