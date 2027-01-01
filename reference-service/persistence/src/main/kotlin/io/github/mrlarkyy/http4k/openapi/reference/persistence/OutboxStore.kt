package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.OUTBOX_EVENT
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.jooq.impl.SQLDataType
import javax.sql.DataSource

// Any constant does, as long as every relay of one database uses the same one.
private const val PUBLISHER_LOCK = 0x6F7574626F78L

/** The publishing side of the outbox. */
public class OutboxStore(
    dataSource: DataSource,
) {
    private val context = DSL.using(dataSource, SQLDialect.POSTGRES)

    /**
     * Passes up to [limit] pending events, oldest first, to [publish] and marks those whose ids it returns.
     * Returns how many were marked, or `null` without calling [publish] if another publisher is active.
     *
     * All of it is one transaction that holds the publisher lock, so it stays open while [publish] runs.
     * If [publish] throws, nothing is marked.
     */
    public fun publishPending(
        limit: Int,
        publish: (List<PendingEvent>) -> Collection<Long>,
    ): Int? {
        require(limit > 0) { "OutboxStore.publishPending limit must be positive, was $limit" }
        return context.transactionResult { configuration ->
            val transaction = configuration.dsl()
            if (!transaction.tryLock()) return@transactionResult null
            val pending = transaction.pending(limit)
            if (pending.isEmpty()) return@transactionResult 0
            transaction.markPublished(publish(pending))
        }
    }

    /** How many events are not published yet. Takes no lock, so it does not wait for a publisher. */
    public fun countPending(): Int = context.fetchCount(OUTBOX_EVENT, OUTBOX_EVENT.PUBLISHED_AT.isNull)

    private fun DSLContext.tryLock(): Boolean =
        select(DSL.function("pg_try_advisory_xact_lock", SQLDataType.BOOLEAN, DSL.`val`(PUBLISHER_LOCK)))
            .fetchSingle()
            .value1()

    private fun DSLContext.pending(limit: Int): List<PendingEvent> =
        selectFrom(OUTBOX_EVENT)
            .where(OUTBOX_EVENT.PUBLISHED_AT.isNull)
            .orderBy(OUTBOX_EVENT.ID)
            .limit(limit)
            .fetch()
            .map { PendingEvent(it.id, it.eventId, it.aggregateId, it.eventType, it.payload, it.traceParent) }

    private fun DSLContext.markPublished(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return update(OUTBOX_EVENT)
            .set(OUTBOX_EVENT.PUBLISHED_AT, DSL.currentOffsetDateTime())
            .where(OUTBOX_EVENT.ID.`in`(ids))
            .execute()
    }
}
