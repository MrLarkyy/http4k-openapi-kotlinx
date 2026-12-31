package io.github.mrlarkyy.http4k.openapi.samples.javausage

import kotlinx.serialization.Serializable

/** A part of an [Item]. */
@Serializable
data class Inner(
    val id: String,
)
