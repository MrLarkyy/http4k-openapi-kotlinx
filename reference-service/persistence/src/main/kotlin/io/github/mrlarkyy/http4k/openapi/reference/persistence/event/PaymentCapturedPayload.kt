package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

import kotlinx.serialization.Serializable

@Serializable
internal data class PaymentCapturedPayload(
    val paymentId: String,
    val orderId: String,
    val amountMinor: Long,
    val currency: String,
    val occurredAt: String,
)
