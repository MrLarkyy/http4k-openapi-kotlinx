package io.github.mrlarkyy.http4k.openapi.reference.domain.order

/** Where an [Order] is in its life. */
public enum class OrderStatus {
    /** Accepted and waiting for payment. */
    PLACED,

    /** Paid; no further change. */
    PAID,

    /** Cancelled before payment; no further change. */
    CANCELLED,
}
