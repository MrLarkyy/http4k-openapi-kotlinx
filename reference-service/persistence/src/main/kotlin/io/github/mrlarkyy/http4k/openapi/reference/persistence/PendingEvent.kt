package io.github.mrlarkyy.http4k.openapi.reference.persistence

import java.util.UUID

/**
 * A stored event that is not yet marked as published. A higher [id] was stored later for the same aggregate.
 * [traceParent] is the W3C `traceparent` of the span that stored it, `null` if there was none.
 */
public data class PendingEvent(
    val id: Long,
    val eventId: UUID,
    val aggregateId: UUID,
    val eventType: String,
    val payload: String,
    val traceParent: String? = null,
)
