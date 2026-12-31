package io.github.mrlarkyy.http4k.openapi.reference.domain.port

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment

/** Storage of payments, bound to one transaction. An order has at most one payment. */
public interface PaymentRepository {
    /** Stores a new payment. */
    public fun add(payment: Payment)

    /** The payment of the order [orderId], or `null` if it has none. */
    public fun findByOrder(orderId: OrderId): Payment?
}
