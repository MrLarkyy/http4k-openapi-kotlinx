package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.EventOutbox
import io.github.mrlarkyy.http4k.openapi.reference.persistence.event.EventCodec
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.OUTBOX_EVENT
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import org.jooq.DSLContext
import java.time.ZoneOffset
import java.util.UUID

// Every event so far belongs to an order, payments included.
private const val AGGREGATE_TYPE = "order"

internal class JooqEventOutbox(
    private val context: DSLContext,
) : EventOutbox {
    override fun append(events: List<DomainEvent>) {
        val traceParent = currentTraceParent()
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
                .set(OUTBOX_EVENT.TRACE_PARENT, traceParent)
                .execute()
        }
    }

    // Only the traceparent of a valid span: tracestate and baggage may carry client data and are not stored.
    private fun currentTraceParent(): String? {
        val headers = mutableMapOf<String, String>()
        W3CTraceContextPropagator.getInstance().inject(Context.current(), headers) { carrier, key, value ->
            carrier?.put(key, value)
        }
        return headers["traceparent"]
    }
}
