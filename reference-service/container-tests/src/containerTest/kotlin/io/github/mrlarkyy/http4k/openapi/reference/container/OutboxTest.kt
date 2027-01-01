package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import io.github.mrlarkyy.http4k.openapi.reference.persistence.JooqTransactor
import io.github.mrlarkyy.http4k.openapi.reference.persistence.OutboxStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.PendingEvent
import org.jooq.SQLDialect
import org.jooq.exception.DataAccessException
import org.jooq.impl.DSL
import java.time.Clock
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val CUSTOMER = CustomerId(UUID.fromString("00000000-0000-0000-0000-0000000000c1"))
private val PAYMENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
private val LINES = listOf(OrderLine("tea", 1, Money(350, Currency.getInstance("EUR"))))

class OutboxTest {
    private val database = PostgresTestDatabase.create().also { DatabaseMigrator(it).migrate() }
    private val transactor = JooqTransactor(database)
    private val placeOrder = PlaceOrder(transactor, Clock.systemUTC(), UUID::randomUUID)
    private val payOrder = PayOrder(transactor, Clock.systemUTC()) { PAYMENT_ID }

    @Test
    fun `a paid order has its events in the order they happened`() {
        payOrder(placeOrder(CUSTOMER, LINES).id)

        assertEquals(
            listOf("order.placed.v1", "order.paid.v1", "payment.captured.v1"),
            pending().map { it.eventType },
        )
    }

    @Test
    fun `the pending count drops by the events that were published`() {
        val store = OutboxStore(database)
        payOrder(placeOrder(CUSTOMER, LINES).id)

        val before = store.countPending()
        store.publishPending(2) { events -> events.map { it.id } }

        assertEquals(3, before)
        assertEquals(1, store.countPending())
    }

    @Test
    fun `a payment that is rolled back leaves no event`() {
        payOrder(placeOrder(CUSTOMER, LINES).id)
        val second = placeOrder(CUSTOMER, LINES).id

        assertFailsWith<DataAccessException> { payOrder(second) }

        assertEquals(listOf("order.placed.v1"), pending().filter { it.aggregateId == second.value }.map { it.eventType })
    }

    // No domain event can grow that large, so the rows are written directly.
    @Test
    fun `an event over the payload limit is refused together with its transaction`() {
        val context = DSL.using(database, SQLDialect.POSTGRES)

        val refusal =
            assertFailsWith<DataAccessException> {
                context.transaction { configuration ->
                    configuration.dsl().execute(
                        "insert into orders (id, customer_id, status, currency) " +
                            "values (gen_random_uuid(), gen_random_uuid(), 'PLACED', 'EUR')",
                    )
                    configuration.dsl().execute(
                        "insert into outbox_event " +
                            "(event_id, aggregate_type, aggregate_id, event_type, payload, occurred_at) " +
                            "values (gen_random_uuid(), 'order', gen_random_uuid(), 'order.placed.v1', " +
                            "repeat('x', 65537), now())",
                    )
                }
            }

        assertEquals("23514", refusal.sqlState())
        assertEquals(0L, context.fetchValue("select count(*) from orders"))
    }

    // Reads the pending events and marks none of them.
    private fun pending(): List<PendingEvent> {
        var pending = emptyList<PendingEvent>()
        OutboxStore(database).publishPending(100) {
            pending = it
            emptyList()
        }
        return pending
    }
}
