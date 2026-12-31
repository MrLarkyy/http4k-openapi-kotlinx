package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.OutboxStore
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Moves the events of the outbox to [publisher], at least once and in order per aggregate. Several relays may
 * run on one database; only one of them publishes at a time.
 *
 * The publisher belongs to the caller, who closes it after [run] returned.
 */
public class OutboxRelay(
    private val store: OutboxStore,
    publisher: EventPublisher,
    private val batchSize: Int = 100,
    private val pause: Duration = Duration.ofSeconds(1),
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(OutboxRelay::class.java)
    private val batches = OrderedBatchPublisher(publisher)
    private val closed = CountDownLatch(1)

    init {
        require(batchSize > 0) { "OutboxRelay.batchSize must be positive, was $batchSize" }
    }

    /**
     * Publishes one batch of pending events and returns how many were marked as published; zero also when
     * another relay is publishing. A failed event is logged and stays pending.
     */
    public fun publishBatch(): Int {
        var failure: PublishFailure? = null
        val published =
            store.publishPending(batchSize) { events ->
                val outcome = batches.publish(events)
                failure = outcome.failure
                outcome.acknowledged
            }
        failure?.let { log.warn("Event {} was not published, it stays pending: {}", it.eventId, failureTrace(it.cause)) }
        return published ?: 0
    }

    /** Publishes batches until [close], pausing whenever a batch was not full, which includes every failure. */
    public fun run() {
        while (closed.count > 0) {
            val published =
                try {
                    publishBatch()
                } catch (e: Exception) {
                    log.warn("Publishing a batch failed, retrying after a pause: {}", failureTrace(e))
                    0
                }
            if (published < batchSize && awaitClose()) return
        }
    }

    /** Makes [run] return after the current batch. Safe to call from any thread. */
    override fun close() {
        closed.countDown()
    }

    // True when the relay should stop: it was closed or its thread interrupted.
    private fun awaitClose(): Boolean =
        try {
            closed.await(pause.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            true
        }
}
