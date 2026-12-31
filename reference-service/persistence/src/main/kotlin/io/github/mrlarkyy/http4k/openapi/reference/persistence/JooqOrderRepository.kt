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
import org.jooq.DSLContext
import java.util.Currency

internal class JooqOrderRepository(
    private val context: DSLContext,
) : OrderRepository {
    override fun load(id: OrderId): Order? {
        val order =
            context
                .selectFrom(ORDERS)
                .where(ORDERS.ID.eq(id.value))
                .forUpdate()
                .fetchOne() ?: return null
        val currency = Currency.getInstance(order.currency)
        val lines =
            context
                .selectFrom(ORDER_LINE)
                .where(ORDER_LINE.ORDER_ID.eq(id.value))
                .orderBy(ORDER_LINE.POSITION)
                .fetch()
                .map { OrderLine(it.sku, it.quantity, Money(it.unitPriceMinor, currency)) }
        return Order(id, CustomerId(order.customerId), lines, OrderStatus.valueOf(order.status))
    }

    override fun add(order: Order) {
        context
            .insertInto(ORDERS)
            .set(ORDERS.ID, order.id.value)
            .set(ORDERS.CUSTOMER_ID, order.customerId.value)
            .set(ORDERS.STATUS, order.status.name)
            .set(ORDERS.CURRENCY, order.total.currency.currencyCode)
            .execute()
        val inserts =
            order.lines.mapIndexed { position, line ->
                context
                    .insertInto(ORDER_LINE)
                    .set(ORDER_LINE.ORDER_ID, order.id.value)
                    .set(ORDER_LINE.POSITION, position)
                    .set(ORDER_LINE.SKU, line.sku)
                    .set(ORDER_LINE.QUANTITY, line.quantity)
                    .set(ORDER_LINE.UNIT_PRICE_MINOR, line.unitPrice.minorUnits)
            }
        context.batch(inserts).execute()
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
