package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.port.EventOutbox
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.OrderRepository
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.PaymentRepository
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import org.jooq.DSLContext

internal class JooqUnitOfWork(
    context: DSLContext,
) : UnitOfWork {
    override val orders: OrderRepository = JooqOrderRepository(context)
    override val payments: PaymentRepository = JooqPaymentRepository(context)
    override val events: EventOutbox = JooqEventOutbox(context)
}
