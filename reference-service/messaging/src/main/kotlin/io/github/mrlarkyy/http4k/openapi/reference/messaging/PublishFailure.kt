package io.github.mrlarkyy.http4k.openapi.reference.messaging

import java.util.UUID

/** The event [eventId] was not acknowledged. */
internal data class PublishFailure(
    val eventId: UUID,
    val cause: Exception,
)
