package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** An amount in the minor units of an ISO 4217 [currency]. */
@Serializable
@SerialName("Money")
internal data class MoneyDto(
    val minorUnits: Long,
    val currency: String,
)
