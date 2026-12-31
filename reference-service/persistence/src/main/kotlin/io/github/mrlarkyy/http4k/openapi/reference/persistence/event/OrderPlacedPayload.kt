package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

import kotlinx.serialization.Serializable

@Serializable
internal data class OrderPlacedPayload(
    val orderId: String,
    val customerId: String,
    val totalMinor: Long,
    val currency: String,
    val occurredAt: String,
)
