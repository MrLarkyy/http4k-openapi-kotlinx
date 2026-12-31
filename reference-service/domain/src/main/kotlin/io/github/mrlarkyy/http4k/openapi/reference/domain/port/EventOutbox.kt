package io.github.mrlarkyy.http4k.openapi.reference.domain.port

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent

/** Events waiting to be published, bound to one transaction. */
public interface EventOutbox {
    /**
     * Stores [events] in their order; they are published only if the transaction commits.
     *
     * The caller must hold the lock of the aggregate, so that its events are stored in commit order.
     */
    public fun append(events: List<DomainEvent>)
}
