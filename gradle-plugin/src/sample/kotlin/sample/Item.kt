package sample

import kotlinx.serialization.Serializable

/** Body of the sample contract. */
@Serializable
public data class Item(
    val name: String,
    val count: Int,
)
