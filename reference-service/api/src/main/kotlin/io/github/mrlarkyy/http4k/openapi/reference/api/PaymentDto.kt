package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("Payment")
internal data class PaymentDto(
    val id: String,
    val orderId: String,
    val amount: MoneyDto,
    val capturedAt: String,
)
