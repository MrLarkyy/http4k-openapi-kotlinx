package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.Objects;

/**
 * Money captured for an order.
 *
 * @param id the UUID of the payment
 * @param orderId the UUID of the paid order
 * @param amount the captured amount
 * @param capturedAt the ISO 8601 instant of the capture
 */
public record Payment(String id, String orderId, Money amount, String capturedAt) {
    public Payment {
        Objects.requireNonNull(id, "Payment.id");
        Objects.requireNonNull(orderId, "Payment.orderId");
        Objects.requireNonNull(amount, "Payment.amount");
        Objects.requireNonNull(capturedAt, "Payment.capturedAt");
    }
}
