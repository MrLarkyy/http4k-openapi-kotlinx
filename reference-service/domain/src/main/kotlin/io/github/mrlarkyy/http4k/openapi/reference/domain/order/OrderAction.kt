package io.github.mrlarkyy.http4k.openapi.reference.domain.order

/** A change requested on an existing [Order]. */
public enum class OrderAction {
    /** [Order.pay]. */
    PAY,

    /** [Order.cancel]. */
    CANCEL,
}
