package io.github.mrlarkyy.http4k.openapi.reference.domain.event

import java.time.Instant
import java.util.UUID

/** Something that happened in the domain. */
public sealed interface DomainEvent {
    /** The order the event belongs to; events with the same id keep their order. */
    public val aggregateId: UUID

    /** When it happened. */
    public val occurredAt: Instant
}
