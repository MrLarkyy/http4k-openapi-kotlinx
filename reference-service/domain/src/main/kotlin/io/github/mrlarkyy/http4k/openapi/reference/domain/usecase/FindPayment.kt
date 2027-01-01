package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor

/** Reads the payment of an order without locking the order. */
public class FindPayment(
    private val transactor: Transactor,
) {
    /**
     * Returns the payment of the order [orderId].
     *
     * @throws OrderNotFoundException if there is no such order
     * @throws PaymentNotFoundException if the order has not been paid
     */
    public operator fun invoke(orderId: OrderId): Payment =
        transactor.inTransaction { unitOfWork ->
            unitOfWork.orders.find(orderId) ?: throw OrderNotFoundException(orderId)
            unitOfWork.payments.findByOrder(orderId) ?: throw PaymentNotFoundException(orderId)
        }
}
