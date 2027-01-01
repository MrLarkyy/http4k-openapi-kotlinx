package io.github.mrlarkyy.http4k.openapi.reference.client;

/** Where an order is in its life. */
public enum OrderStatus {
    /** Accepted and waiting for payment. */
    PLACED,

    /** Paid; no further change. */
    PAID,

    /** Cancelled before payment; no further change. */
    CANCELLED
}
