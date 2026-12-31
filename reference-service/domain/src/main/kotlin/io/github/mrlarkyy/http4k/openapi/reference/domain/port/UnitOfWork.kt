package io.github.mrlarkyy.http4k.openapi.reference.domain.port

/** The repositories of one transaction. They must not be used after it ended. */
public interface UnitOfWork {
    /** Orders, read and written in this transaction. */
    public val orders: OrderRepository

    /** Payments, read and written in this transaction. */
    public val payments: PaymentRepository

    /** Events of the state changes of this transaction. */
    public val events: EventOutbox
}
