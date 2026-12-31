package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderCancelled
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPaid
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPlaced
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.PaymentCaptured
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Currency
import java.util.UUID

/** The wire form of the domain events. The type names are a contract with consumers, independent of class names. */
public object EventCodec {
    /** Type of the event of a placed order. */
    public const val ORDER_PLACED: String = "order.placed.v1"

    /** Type of the event of a paid order. */
    public const val ORDER_PAID: String = "order.paid.v1"

    /** Type of the event of a cancelled order. */
    public const val ORDER_CANCELLED: String = "order.cancelled.v1"

    /** Type of the event of a captured payment. */
    public const val PAYMENT_CAPTURED: String = "payment.captured.v1"

    internal fun encode(event: DomainEvent): EncodedEvent =
        when (event) {
            is OrderPlaced -> EncodedEvent(ORDER_PLACED, Json.encodeToString(payload(event)))
            is OrderPaid -> EncodedEvent(ORDER_PAID, Json.encodeToString(payload(event)))
            is OrderCancelled -> EncodedEvent(ORDER_CANCELLED, Json.encodeToString(payload(event)))
            is PaymentCaptured -> EncodedEvent(PAYMENT_CAPTURED, Json.encodeToString(payload(event)))
        }

    /**
     * Reads the [payload] of an event of type [ORDER_PAID].
     *
     * @throws IllegalArgumentException if it is not such a payload
     */
    public fun decodeOrderPaid(payload: String): OrderPaid {
        val paid = Json.decodeFromString<OrderPaidPayload>(payload)
        val occurredAt =
            try {
                Instant.parse(paid.occurredAt)
            } catch (e: DateTimeParseException) {
                throw IllegalArgumentException("OrderPaid.occurredAt is not an instant", e)
            }
        return OrderPaid(
            orderId = OrderId(UUID.fromString(paid.orderId)),
            customerId = CustomerId(UUID.fromString(paid.customerId)),
            total = Money(paid.totalMinor, Currency.getInstance(paid.currency)),
            occurredAt = occurredAt,
        )
    }

    private fun payload(event: OrderPlaced): OrderPlacedPayload =
        OrderPlacedPayload(
            orderId = event.orderId.value.toString(),
            customerId = event.customerId.value.toString(),
            totalMinor = event.total.minorUnits,
            currency = event.total.currency.currencyCode,
            occurredAt = event.occurredAt.toString(),
        )

    private fun payload(event: OrderPaid): OrderPaidPayload =
        OrderPaidPayload(
            orderId = event.orderId.value.toString(),
            customerId = event.customerId.value.toString(),
            totalMinor = event.total.minorUnits,
            currency = event.total.currency.currencyCode,
            occurredAt = event.occurredAt.toString(),
        )

    private fun payload(event: OrderCancelled): OrderCancelledPayload =
        OrderCancelledPayload(
            orderId = event.orderId.value.toString(),
            occurredAt = event.occurredAt.toString(),
        )

    private fun payload(event: PaymentCaptured): PaymentCapturedPayload =
        PaymentCapturedPayload(
            paymentId = event.paymentId.value.toString(),
            orderId = event.orderId.value.toString(),
            amountMinor = event.amount.minorUnits,
            currency = event.amount.currency.currencyCode,
            occurredAt = event.occurredAt.toString(),
        )
}
