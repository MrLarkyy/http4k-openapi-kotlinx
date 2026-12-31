package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("Order")
internal data class OrderDto(
    val id: String,
    val customerId: String,
    val lines: List<OrderLineDto>,
    val total: MoneyDto,
    val status: OrderStatusDto,
)
