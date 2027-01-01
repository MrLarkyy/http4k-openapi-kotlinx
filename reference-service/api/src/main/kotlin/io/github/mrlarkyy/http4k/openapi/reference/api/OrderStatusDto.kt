package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("OrderStatus")
internal enum class OrderStatusDto {
    PLACED,
    PAID,
    CANCELLED,
}
