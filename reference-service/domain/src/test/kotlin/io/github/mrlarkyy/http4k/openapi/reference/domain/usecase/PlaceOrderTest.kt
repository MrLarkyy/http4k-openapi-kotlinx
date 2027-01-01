package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.InvalidOrderException
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlaceOrderTest {
    private val eur = Currency.getInstance("EUR")

    // An invalid order must be refused before anything is written.
    private val untouched =
        object : Transactor {
            override fun <T> inTransaction(block: (UnitOfWork) -> T): T = error("A transaction was opened")
        }
    private val placeOrder =
        PlaceOrder(untouched, Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneOffset.UTC)) { UUID(0, 1) }

    @Test
    fun `placing an order whose total does not fit is reported as an invalid order`() {
        val failure = assertFailsWith<InvalidOrderException> { place(OrderLine("pen", 2, Money(Long.MAX_VALUE, eur))) }

        assertEquals("The order total is too large", failure.message)
    }

    @Test
    fun `placing an order without lines is reported as invalid without its generated id`() {
        val failure = assertFailsWith<InvalidOrderException> { place() }

        assertEquals("An order must have 1 to 100 lines, had 0", failure.message)
    }

    private fun place(vararg lines: OrderLine) = placeOrder(CustomerId(UUID(0, 2)), lines.toList())
}
