package io.github.mrlarkyy.http4k.openapi.samples.javausage

import kotlinx.serialization.Serializable

/** The body of the example route. */
@Serializable
data class Item(
    val name: String,
    val count: Int,
    val inner: Inner,
)
