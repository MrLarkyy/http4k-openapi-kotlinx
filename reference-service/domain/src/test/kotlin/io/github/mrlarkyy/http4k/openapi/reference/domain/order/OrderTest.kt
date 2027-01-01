package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPaid
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.PaymentCaptured
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.PaymentId
import java.time.Instant
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OrderTest {
    private val eur = Currency.getInstance("EUR")
    private val at = Instant.parse("2026-01-15T10:00:00Z")
    private val orderId = OrderId(UUID(0, 1))
    private val customerId = CustomerId(UUID(0, 2))
    private val paymentId = PaymentId(UUID(0, 3))

    @Test
    fun `paying a placed order records the total in the event`() {
        val paid = order(line(quantity = 3, price = 250), line(quantity = 1, price = 99)).pay(at)

        assertEquals(OrderStatus.PAID, paid.state.status)
        assertEquals(listOf(OrderPaid(orderId, customerId, Money(849, eur), at)), paid.events)
    }

    @Test
    fun `capturing a payment takes the amount from the paid order`() {
        val paid = order(line(quantity = 2, price = 150)).pay(at).state

        val captured = Payment.capture(paymentId, paid, at)

        assertEquals(Payment(paymentId, orderId, Money(300, eur), at), captured.state)
        assertEquals(listOf(PaymentCaptured(paymentId, orderId, Money(300, eur), at)), captured.events)
    }

    @Test
    fun `capturing a payment for an unpaid order is rejected`() {
        val failure = assertFailsWith<IllegalArgumentException> { Payment.capture(paymentId, order(line()), at) }

        assertContains(failure.message.orEmpty(), "needs a paid order")
    }

    @Test
    fun `a paid or cancelled order rejects every further change`() {
        val paid = order(line()).pay(at).state
        val cancelled = order(line()).cancel(at).state

        assertRejected(OrderStatus.PAID, OrderAction.PAY) { paid.pay(at) }
        assertRejected(OrderStatus.PAID, OrderAction.CANCEL) { paid.cancel(at) }
        assertRejected(OrderStatus.CANCELLED, OrderAction.PAY) { cancelled.pay(at) }
        assertRejected(OrderStatus.CANCELLED, OrderAction.CANCEL) { cancelled.cancel(at) }
    }

    @Test
    fun `an order without one to a hundred lines of one currency is rejected`() {
        val dollars = OrderLine("usd", 1, Money(1, Currency.getInstance("USD")))

        assertInvalid("had 0") { order() }
        assertInvalid("had 101") { order(*Array(101) { line() }) }
        assertInvalid("one currency") { order(line(), dollars) }
    }

    @Test
    fun `an order line with a bad article or quantity is rejected`() {
        assertInvalid("blank") { line(sku = " ") }
        assertInvalid("had 65") { line(sku = "a".repeat(65)) }
        assertInvalid("control characters") { line(sku = "pen\u0000") }
        assertInvalid("was 0") { line(quantity = 0) }
    }

    private fun line(
        sku: String = "pen",
        quantity: Int = 1,
        price: Long = 100,
    ) = OrderLine(sku, quantity, Money(price, eur))

    private fun order(vararg lines: OrderLine) = Order.place(orderId, customerId, lines.toList(), at).state

    private fun assertRejected(
        status: OrderStatus,
        action: OrderAction,
        change: () -> Unit,
    ) {
        val failure = assertFailsWith<IllegalOrderTransitionException> { change() }

        assertEquals(Triple(orderId, status, action), Triple(failure.orderId, failure.status, failure.action))
    }

    private fun assertInvalid(
        reason: String,
        create: () -> Unit,
    ) {
        val failure = assertFailsWith<IllegalArgumentException> { create() }

        assertContains(failure.message.orEmpty(), reason)
    }
}
