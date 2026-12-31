package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("OrderLine")
internal data class OrderLineDto(
    val sku: String,
    val quantity: Int,
    val unitPrice: MoneyDto,
)
