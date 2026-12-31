package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.PendingEvent
import java.util.concurrent.Future

/** Sends events to their consumers. */
public fun interface EventPublisher {
    /**
     * Starts sending [event]. The future completes when the event is safely stored by the receiver,
     * or fails if it may not be; it must complete in bounded time.
     */
    public fun publish(event: PendingEvent): Future<*>
}
