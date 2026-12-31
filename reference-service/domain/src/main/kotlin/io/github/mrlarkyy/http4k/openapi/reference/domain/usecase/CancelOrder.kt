package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import java.time.Clock
import java.time.temporal.ChronoUnit

/** Cancels a placed order. */
public class CancelOrder(
    private val transactor: Transactor,
    private val clock: Clock,
) {
    /**
     * Returns the cancelled order [orderId].
     *
     * @throws OrderNotFoundException if there is no such order
     * @throws io.github.mrlarkyy.http4k.openapi.reference.domain.order.IllegalOrderTransitionException
     *   if the order is not placed
     */
    public operator fun invoke(orderId: OrderId): Order =
        transactor.inTransaction { unitOfWork ->
            val order = unitOfWork.orders.load(orderId) ?: throw OrderNotFoundException(orderId)
            val cancelled = order.cancel(clock.instant().truncatedTo(ChronoUnit.MICROS))
            unitOfWork.orders.update(cancelled.state)
            unitOfWork.events.append(cancelled.events)
            cancelled.state
        }
}
