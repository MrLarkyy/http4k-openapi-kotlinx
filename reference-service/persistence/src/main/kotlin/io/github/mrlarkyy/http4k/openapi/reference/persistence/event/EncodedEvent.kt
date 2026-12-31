package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

/** A domain event as it is stored: its [type] name and its JSON [payload]. */
internal data class EncodedEvent(
    val type: String,
    val payload: String,
)
