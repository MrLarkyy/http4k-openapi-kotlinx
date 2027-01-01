package io.github.mrlarkyy.http4k.openapi.reference.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Documents the problem details that `filters` writes; the service never encodes it. */
@Serializable
@SerialName("Problem")
internal data class ProblemDto(
    val type: String,
    val title: String,
    val status: Int,
    val detail: String? = null,
)
