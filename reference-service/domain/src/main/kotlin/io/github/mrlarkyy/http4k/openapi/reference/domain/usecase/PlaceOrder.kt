package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Places a new order. */
public class PlaceOrder(
    private val transactor: Transactor,
    private val clock: Clock,
    private val newId: () -> UUID,
) {
    /** Stores and returns the new order of [customerId] over [lines]. */
    public operator fun invoke(
        customerId: CustomerId,
        lines: List<OrderLine>,
    ): Order {
        // Microseconds are what Postgres stores, so a stored instant reads back equal.
        val at = clock.instant().truncatedTo(ChronoUnit.MICROS)
        val placed = Order.place(OrderId(newId()), customerId, lines, at)
        transactor.inTransaction { unitOfWork ->
            unitOfWork.orders.add(placed.state)
            unitOfWork.events.append(placed.events)
        }
        return placed.state
    }
}
