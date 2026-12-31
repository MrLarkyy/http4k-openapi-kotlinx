package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.EventOutbox
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.OrderRepository
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.PaymentRepository
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.opentelemetry.api.OpenTelemetry
import org.http4k.core.HttpHandler
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** The ports kept in maps, without rollback: no test here depends on an undone write. */
class InMemoryPorts :
    Transactor,
    UnitOfWork {
    val storedOrders = LinkedHashMap<OrderId, Order>()
    private val storedPayments = HashMap<OrderId, Payment>()
    private var ids = 0L

    /** Reading this order fails the way a corrupted row does. */
    var corrupted: OrderId? = null

    /** Another transaction holds the lock of this order, so a locking load of it does not get through. */
    var lockedElsewhere: OrderId? = null

    override val orders: OrderRepository =
        object : OrderRepository {
            override fun load(id: OrderId): Order? {
                check(id != lockedElsewhere) { "The order is locked by another transaction" }
                return find(id)
            }

            override fun find(id: OrderId): Order? {
                require(id != corrupted) { CORRUPTION_MARKER }
                return storedOrders[id]
            }

            override fun add(order: Order) {
                storedOrders[order.id] = order
            }

            override fun update(order: Order) {
                storedOrders[order.id] = order
            }
        }

    override val payments: PaymentRepository =
        object : PaymentRepository {
            override fun add(payment: Payment) {
                storedPayments[payment.orderId] = payment
            }

            override fun findByOrder(orderId: OrderId): Payment? = storedPayments[orderId]
        }

    override val events: EventOutbox =
        object : EventOutbox {
            override fun append(events: List<DomainEvent>) = Unit
        }

    override fun <T> inTransaction(block: (UnitOfWork) -> T): T = block(this)

    fun api(openTelemetry: OpenTelemetry = OpenTelemetry.noop()): HttpHandler {
        val clock = Clock.fixed(Instant.parse("2026-01-15T10:30:00Z"), ZoneOffset.UTC)
        val newId = { UUID(0, ++ids) }
        return referenceApi(
            PlaceOrder(this, clock, newId),
            FindOrder(this),
            CancelOrder(this, clock),
            PayOrder(this, clock, newId),
            FindPayment(this),
            openTelemetry = openTelemetry,
        )
    }

    companion object {
        const val CORRUPTION_MARKER = "secret-row-content"
    }
}
