package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.Transition
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.InvalidOrderException
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Places a new order. */
public class PlaceOrder(
    private val transactor: Transactor,
    private val clock: Clock,
    private val newId: () -> UUID,
) {
    /**
     * Stores and returns the new order of [customerId] over [lines].
     *
     * @throws InvalidOrderException if the lines do not make an order, or its total does not fit
     */
    public operator fun invoke(
        customerId: CustomerId,
        lines: List<OrderLine>,
    ): Order {
        // Microseconds are what Postgres stores, so a stored instant reads back equal.
        val at = clock.instant().truncatedTo(ChronoUnit.MICROS)
        val placed = place(customerId, lines, at)
        transactor.inTransaction { unitOfWork ->
            unitOfWork.orders.add(placed.state)
            unitOfWork.events.append(placed.events)
        }
        return placed.state
    }

    private fun place(
        customerId: CustomerId,
        lines: List<OrderLine>,
        at: Instant,
    ): Transition<Order> =
        try {
            Order.place(OrderId(newId()), customerId, lines, at)
        } catch (e: IllegalArgumentException) {
            throw InvalidOrderException(e.message ?: "The order is not valid", e)
        } catch (e: ArithmeticException) {
            throw InvalidOrderException("The order total is too large", e)
        }
}
