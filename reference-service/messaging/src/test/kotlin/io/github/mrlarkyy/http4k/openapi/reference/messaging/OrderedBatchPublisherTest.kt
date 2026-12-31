package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.PendingEvent
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals

class OrderedBatchPublisherTest {
    private val firstOrder = UUID(0, 1)
    private val secondOrder = UUID(0, 2)
    private val sent = mutableListOf<Long>()

    @Test
    fun `a failed event holds back the later events of its aggregate`() {
        val batch = listOf(event(1, secondOrder), event(2, firstOrder), event(3, firstOrder), event(4, secondOrder))

        val outcome = publisherFailing(2).publish(batch)

        assertEquals(listOf(1L, 2L), sent)
        assertEquals(listOf(1L), outcome.acknowledged)
        assertEquals(UUID(1, 2), outcome.failure?.eventId)
    }

    @Test
    fun `an event that fails at once stops the sends of its round`() {
        val batch = listOf(event(1, firstOrder), event(2, secondOrder))

        publisherFailing(1).publish(batch)

        assertEquals(listOf(1L), sent)
    }

    private fun publisherFailing(failingId: Long): OrderedBatchPublisher =
        OrderedBatchPublisher { event ->
            sent += event.id
            if (event.id == failingId) {
                CompletableFuture.failedFuture<Unit>(IllegalStateException("broker down"))
            } else {
                CompletableFuture.completedFuture(Unit)
            }
        }

    private fun event(
        id: Long,
        aggregateId: UUID,
    ): PendingEvent = PendingEvent(id, UUID(1, id), aggregateId, "order.paid.v1", "{}")
}
