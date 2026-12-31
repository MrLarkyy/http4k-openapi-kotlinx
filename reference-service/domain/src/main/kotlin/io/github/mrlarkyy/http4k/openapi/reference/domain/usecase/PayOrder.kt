package io.github.mrlarkyy.http4k.openapi.reference.domain.usecase

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.PaymentId
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Pays a placed order and records the captured payment, both or neither. */
public class PayOrder(
    private val transactor: Transactor,
    private val clock: Clock,
    private val newId: () -> UUID,
) {
    /**
     * Returns the payment of the order [orderId].
     *
     * @throws OrderNotFoundException if there is no such order
     * @throws io.github.mrlarkyy.http4k.openapi.reference.domain.order.IllegalOrderTransitionException
     *   if the order is not placed
     */
    public operator fun invoke(orderId: OrderId): Payment =
        transactor.inTransaction { unitOfWork ->
            // The order is locked before the payment is touched: concurrent use cases take the locks in one order.
            val order = unitOfWork.orders.load(orderId) ?: throw OrderNotFoundException(orderId)
            val at = clock.instant().truncatedTo(ChronoUnit.MICROS)
            val paid = order.pay(at)
            unitOfWork.orders.update(paid.state)
            unitOfWork.events.append(paid.events)
            val captured = Payment.capture(PaymentId(newId()), paid.state, at)
            unitOfWork.payments.add(captured.state)
            unitOfWork.events.append(captured.events)
            captured.state
        }
}
