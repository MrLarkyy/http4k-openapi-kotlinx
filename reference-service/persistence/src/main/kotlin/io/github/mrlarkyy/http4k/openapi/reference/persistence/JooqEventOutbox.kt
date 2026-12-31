package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.EventOutbox
import io.github.mrlarkyy.http4k.openapi.reference.persistence.event.EventCodec
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.OUTBOX_EVENT
import org.jooq.DSLContext
import java.time.ZoneOffset
import java.util.UUID

// Every event so far belongs to an order, payments included.
private const val AGGREGATE_TYPE = "order"

internal class JooqEventOutbox(
    private val context: DSLContext,
) : EventOutbox {
    override fun append(events: List<DomainEvent>) {
        // One statement per event, in list order: the ids are the publishing order.
        events.forEach { event ->
            val encoded = EventCodec.encode(event)
            context
                .insertInto(OUTBOX_EVENT)
                .set(OUTBOX_EVENT.EVENT_ID, UUID.randomUUID())
                .set(OUTBOX_EVENT.AGGREGATE_TYPE, AGGREGATE_TYPE)
                .set(OUTBOX_EVENT.AGGREGATE_ID, event.aggregateId)
                .set(OUTBOX_EVENT.EVENT_TYPE, encoded.type)
                .set(OUTBOX_EVENT.PAYLOAD, encoded.payload)
                .set(OUTBOX_EVENT.OCCURRED_AT, event.occurredAt.atOffset(ZoneOffset.UTC))
                .execute()
        }
    }
}
