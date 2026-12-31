package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderStatus
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.PaymentId
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import io.github.mrlarkyy.http4k.openapi.reference.persistence.JooqTransactor
import org.jooq.exception.DataAccessException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val CUSTOMER = CustomerId(UUID.fromString("00000000-0000-0000-0000-0000000000c1"))
private val PAYMENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
private val EUR = Currency.getInstance("EUR")
private val LINES = listOf(OrderLine("tea", 2, Money(350, EUR)), OrderLine("cup", 1, Money(900, EUR)))

class PersistenceTest {
    private val database = PostgresTestDatabase.create().also { DatabaseMigrator(it).migrate() }
    private val transactor = JooqTransactor(database)

    // Nanoseconds that Postgres cannot store.
    private val clock = Clock.fixed(Instant.parse("2026-03-01T10:15:30.123456789Z"), ZoneOffset.UTC)
    private val placeOrder = PlaceOrder(transactor, clock, UUID::randomUUID)

    @Test
    fun `a placed and paid order reads back as it was written`() {
        val id = placeOrder(CUSTOMER, LINES).id

        val payment = PayOrder(transactor, clock) { PAYMENT_ID }(id)

        val expected =
            Payment(PaymentId(PAYMENT_ID), id, Money(1600, EUR), Instant.parse("2026-03-01T10:15:30.123456Z"))
        assertEquals(expected, payment)
        assertEquals(Order(id, CUSTOMER, LINES, OrderStatus.PAID), stored(id))
        assertEquals(expected, storedPayment(id))
    }

    @Test
    fun `a payment that cannot be stored leaves the order placed`() {
        val payOrder = PayOrder(transactor, clock) { PAYMENT_ID }
        payOrder(placeOrder(CUSTOMER, LINES).id)
        val second = placeOrder(CUSTOMER, LINES).id

        assertFailsWith<DataAccessException> { payOrder(second) }

        assertEquals(OrderStatus.PLACED, stored(second)?.status)
        assertEquals(null, storedPayment(second))
    }

    @Test
    fun `a payment of an order held by another transaction is rejected`() {
        val id = placeOrder(CUSTOMER, LINES).id
        val impatient = JooqTransactor(PostgresTestDatabase.impatient(database))

        val failure =
            transactor.inTransaction { holder ->
                holder.orders.load(id)
                assertFailsWith<DataAccessException> { PayOrder(impatient, clock, UUID::randomUUID)(id) }
            }

        // lock_not_available
        assertEquals("55P03", failure.sqlState())
    }

    @Test
    fun `an order held by another transaction is read without waiting`() {
        val id = placeOrder(CUSTOMER, LINES).id
        val impatient = JooqTransactor(PostgresTestDatabase.impatient(database))

        val read =
            transactor.inTransaction { holder ->
                holder.orders.load(id)
                impatient.inTransaction { it.orders.find(id) }
            }

        assertEquals(Order(id, CUSTOMER, LINES, OrderStatus.PLACED), read)
    }

    private fun stored(id: OrderId): Order? = transactor.inTransaction { it.orders.load(id) }

    private fun storedPayment(id: OrderId): Payment? = transactor.inTransaction { it.payments.findByOrder(id) }
}
