package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.PendingEvent
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future

/**
 * Publishes a batch in rounds of at most one event per aggregate. A round is acknowledged before the next one
 * starts, so an event is never sent while an earlier one of its aggregate may still be lost.
 */
internal class OrderedBatchPublisher(
    private val publisher: EventPublisher,
) {
    /** Publishes [events], given oldest first, and stops after the first round with a failure. */
    fun publish(events: List<PendingEvent>): BatchOutcome {
        val acknowledged = mutableListOf<Long>()
        for (round in rounds(events)) {
            val failure = publishRound(round, acknowledged)
            if (failure != null) return BatchOutcome(acknowledged, failure)
        }
        return BatchOutcome(acknowledged)
    }

    // The n-th event of each aggregate belongs to the n-th round.
    private fun rounds(events: List<PendingEvent>): Collection<List<PendingEvent>> {
        val seen = HashMap<UUID, Int>()
        return events.groupBy { seen.merge(it.aggregateId, 1, Int::plus) }.values
    }

    private fun publishRound(
        round: List<PendingEvent>,
        acknowledged: MutableList<Long>,
    ): PublishFailure? {
        val sent = mutableListOf<Pair<PendingEvent, Future<*>>>()
        for (event in round) {
            val future = send(event)
            sent += event to future
            // A send that fails at once, such as an unreachable broker, has already used up its blocking time:
            // trying the rest of the round would keep the transaction open that long for each of them.
            if (future.state() == Future.State.FAILED) break
        }
        var failure: PublishFailure? = null
        for ((event, future) in sent) {
            try {
                future.get()
                acknowledged += event.id
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return failure ?: PublishFailure(event.eventId, e)
            } catch (e: Exception) {
                failure = failure ?: PublishFailure(event.eventId, e)
            }
        }
        return failure
    }

    private fun send(event: PendingEvent): Future<*> =
        try {
            publisher.publish(event)
        } catch (e: Exception) {
            CompletableFuture.failedFuture<Unit>(e)
        }
}
