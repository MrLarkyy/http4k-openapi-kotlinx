package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor

/** Reads an order without locking it. */
public class FindOrder(
    private val transactor: Transactor,
) {
    /**
     * Returns the order [orderId].
     *
     * @throws OrderNotFoundException if there is no such order
     */
    public operator fun invoke(orderId: OrderId): Order =
        transactor.inTransaction { unitOfWork ->
            unitOfWork.orders.find(orderId) ?: throw OrderNotFoundException(orderId)
        }
}
