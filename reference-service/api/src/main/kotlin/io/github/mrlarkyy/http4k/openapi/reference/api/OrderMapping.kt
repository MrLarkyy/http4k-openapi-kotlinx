package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.InvalidOrderException
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Order
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderStatus
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import java.util.Currency
import java.util.UUID

// Messages name the field and never repeat what the caller sent.

internal fun NewOrderDto.toCustomerId(): CustomerId = CustomerId(field("customerId", "must be a UUID") { UUID.fromString(customerId) })

internal fun NewOrderDto.toLines(): List<OrderLine> = lines.mapIndexed { index, line -> line.toDomain("lines[$index]") }

private fun OrderLineDto.toDomain(path: String): OrderLine {
    val currency =
        field("$path.unitPrice.currency", "must be an ISO 4217 currency code") {
            Currency.getInstance(unitPrice.currency)
        }
    val price = field("$path.unitPrice.minorUnits", "must not be negative") { Money(unitPrice.minorUnits, currency) }
    if (quantity <= 0) throw InvalidOrderException("$path.quantity must be positive")
    // The quantity is checked above, so the constructor can only reject the sku.
    return field("$path.sku", "must be 1 to 64 characters, not blank and without control characters") {
        OrderLine(sku, quantity, price)
    }
}

private fun <T> field(
    name: String,
    rule: String,
    read: () -> T,
): T =
    try {
        read()
    } catch (e: IllegalArgumentException) {
        throw InvalidOrderException("$name $rule", e)
    }

internal fun Order.toDto(): OrderDto =
    OrderDto(
        id = id.value.toString(),
        customerId = customerId.value.toString(),
        lines = lines.map { OrderLineDto(it.sku, it.quantity, it.unitPrice.toDto()) },
        total = total.toDto(),
        status =
            when (status) {
                OrderStatus.PLACED -> OrderStatusDto.PLACED
                OrderStatus.PAID -> OrderStatusDto.PAID
                OrderStatus.CANCELLED -> OrderStatusDto.CANCELLED
            },
    )

internal fun Payment.toDto(): PaymentDto = PaymentDto(id.value.toString(), orderId.value.toString(), amount.toDto(), capturedAt.toString())

private fun Money.toDto(): MoneyDto = MoneyDto(minorUnits, currency.currencyCode)
