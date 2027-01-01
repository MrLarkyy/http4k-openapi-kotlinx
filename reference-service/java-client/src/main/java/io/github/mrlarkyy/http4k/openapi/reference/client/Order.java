package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.List;
import java.util.Objects;

/**
 * An order as the service holds it.
 *
 * @param id the UUID of the order
 * @param customerId the UUID of the customer
 * @param lines the lines of the order, copied
 * @param total the sum of all lines
 * @param status where the order is in its life
 */
public record Order(String id, String customerId, List<OrderLine> lines, Money total, OrderStatus status) {
    public Order {
        Objects.requireNonNull(id, "Order.id");
        Objects.requireNonNull(customerId, "Order.customerId");
        lines = List.copyOf(lines);
        Objects.requireNonNull(total, "Order.total");
        Objects.requireNonNull(status, "Order.status");
    }
}
