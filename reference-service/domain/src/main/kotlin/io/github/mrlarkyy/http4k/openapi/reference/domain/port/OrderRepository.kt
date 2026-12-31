package io.github.mrlarkyy.http4k.openapi.reference.domain.port

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId

/** Storage of orders, bound to one transaction. */
public interface OrderRepository {
    /**
     * The order [id], or `null` if there is none.
     *
     * Locks the order until the transaction ends, so that a second transaction waits before it reads it.
     */
    public fun load(id: OrderId): Order?

    /**
     * The order [id] for reading, or `null` if there is none.
     *
     * Takes no lock and so does not wait for a transaction that holds one. Use [load] to change the order.
     */
    public fun find(id: OrderId): Order?

    /** Stores a new order. */
    public fun add(order: Order)

    /**
     * Stores the status of an order that was added before; its customer and lines never change.
     *
     * @throws IllegalStateException if the order does not exist
     */
    public fun update(order: Order)
}
