package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.List;
import java.util.Objects;

/**
 * An order to place.
 *
 * @param customerId the UUID of the customer
 * @param lines the lines of the order, copied
 */
public record NewOrder(String customerId, List<OrderLine> lines) {
    public NewOrder {
        Objects.requireNonNull(customerId, "NewOrder.customerId");
        lines = List.copyOf(lines);
    }
}
