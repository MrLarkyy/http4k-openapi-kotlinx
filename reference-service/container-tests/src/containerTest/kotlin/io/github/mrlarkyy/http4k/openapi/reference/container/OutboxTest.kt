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
import org.jooq.exception.DataAccessException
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
    fun `a payment that is rolled back leaves no event`() {
        payOrder(placeOrder(CUSTOMER, LINES).id)
        val second = placeOrder(CUSTOMER, LINES).id

        assertFailsWith<DataAccessException> { payOrder(second) }

        assertEquals(listOf("order.placed.v1"), pending().filter { it.aggregateId == second.value }.map { it.eventType })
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
