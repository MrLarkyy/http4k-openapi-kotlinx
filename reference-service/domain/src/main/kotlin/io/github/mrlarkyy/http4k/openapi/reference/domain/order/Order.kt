package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import io.github.mrlarkyy.http4k.openapi.reference.domain.Transition
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderCancelled
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPaid
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPlaced
import java.time.Instant

private const val MAX_LINES = 100

/**
 * An order of 1 to 100 lines in one currency.
 *
 * The constructor restores an order in any status; a new order comes from [place].
 */
public data class Order(
    val id: OrderId,
    val customerId: CustomerId,
    val lines: List<OrderLine>,
    val status: OrderStatus,
) {
    init {
        require(lines.size in 1..MAX_LINES) {
            "Order ${id.value} must have 1 to $MAX_LINES lines, had ${lines.size}"
        }
        require(lines.all { it.unitPrice.currency == lines.first().unitPrice.currency }) {
            "Order ${id.value} must use one currency"
        }
    }

    /** Sum of all line totals. */
    val total: Money = lines.map { it.total }.reduce(Money::plus)

    /** Marks a placed order as paid. */
    public fun pay(at: Instant): Transition<Order> {
        requirePlaced(OrderAction.PAY)
        return Transition(copy(status = OrderStatus.PAID), listOf(OrderPaid(id, customerId, total, at)))
    }

    /** Cancels a placed order. */
    public fun cancel(at: Instant): Transition<Order> {
        requirePlaced(OrderAction.CANCEL)
        return Transition(copy(status = OrderStatus.CANCELLED), listOf(OrderCancelled(id, at)))
    }

    private fun requirePlaced(action: OrderAction) {
        if (status != OrderStatus.PLACED) throw IllegalOrderTransitionException(id, status, action)
    }

    public companion object {
        /** A new order in status [OrderStatus.PLACED]. */
        public fun place(
            id: OrderId,
            customerId: CustomerId,
            lines: List<OrderLine>,
            at: Instant,
        ): Transition<Order> {
            val order = Order(id, customerId, lines.toList(), OrderStatus.PLACED)
            return Transition(order, listOf(OrderPlaced(id, customerId, order.total, at)))
        }
    }
}
