package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

import kotlinx.serialization.Serializable

@Serializable
internal data class OrderCancelledPayload(
    val orderId: String,
    val occurredAt: String,
)
