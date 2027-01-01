package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("NewOrder")
internal data class NewOrderDto(
    val customerId: String,
    val lines: List<OrderLineDto>,
)
