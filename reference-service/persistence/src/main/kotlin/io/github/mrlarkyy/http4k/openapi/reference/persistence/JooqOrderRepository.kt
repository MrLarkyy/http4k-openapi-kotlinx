package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderStatus
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.OrderRepository
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.ORDERS
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.ORDER_LINE
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.tables.records.OrdersRecord
import org.jooq.DSLContext
import org.jooq.impl.DSL
import java.util.Currency

internal class JooqOrderRepository(
    private val context: DSLContext,
) : OrderRepository {
    override fun load(id: OrderId): Order? = select(id).forUpdate().fetchOne()?.let(::toOrder)

    override fun find(id: OrderId): Order? = select(id).fetchOne()?.let(::toOrder)

    private fun select(id: OrderId) = context.selectFrom(ORDERS).where(ORDERS.ID.eq(id.value))

    private fun toOrder(row: OrdersRecord): Order {
        val currency = Currency.getInstance(row.currency)
        val lines =
            context
                .selectFrom(ORDER_LINE)
                .where(ORDER_LINE.ORDER_ID.eq(row.id))
                .orderBy(ORDER_LINE.POSITION)
                .fetch()
                .map { OrderLine(it.sku, it.quantity, Money(it.unitPriceMinor, currency)) }
        return Order(OrderId(row.id), CustomerId(row.customerId), lines, OrderStatus.valueOf(row.status))
    }

    override fun add(order: Order) {
        context
            .insertInto(ORDERS)
            .set(ORDERS.ID, order.id.value)
            .set(ORDERS.CUSTOMER_ID, order.customerId.value)
            .set(ORDERS.STATUS, order.status.name)
            .set(ORDERS.CURRENCY, order.total.currency.currencyCode)
            .execute()
        val rows =
            order.lines.mapIndexed { position, line ->
                DSL.row(order.id.value, position, line.sku, line.quantity, line.unitPrice.minorUnits)
            }
        context
            .insertInto(
                ORDER_LINE,
                ORDER_LINE.ORDER_ID,
                ORDER_LINE.POSITION,
                ORDER_LINE.SKU,
                ORDER_LINE.QUANTITY,
                ORDER_LINE.UNIT_PRICE_MINOR,
            ).valuesOfRows(rows)
            .execute()
    }

    override fun update(order: Order) {
        val rows =
            context
                .update(ORDERS)
                .set(ORDERS.STATUS, order.status.name)
                .where(ORDERS.ID.eq(order.id.value))
                .execute()
        check(rows == 1) { "Order ${order.id.value} does not exist, its status ${order.status} was not stored" }
    }
}
