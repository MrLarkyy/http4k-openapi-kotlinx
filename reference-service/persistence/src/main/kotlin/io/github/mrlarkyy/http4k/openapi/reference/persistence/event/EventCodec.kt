package io.github.mrlarkyy.http4k.openapi.reference.persistence.event

import io.github.mrlarkyy.http4k.openapi.reference.domain.event.DomainEvent
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderCancelled
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPaid
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.OrderPlaced
import io.github.mrlarkyy.http4k.openapi.reference.domain.event.PaymentCaptured
import kotlinx.serialization.json.Json

/** The wire form of the domain events. The type names are a contract with consumers, independent of class names. */
internal object EventCodec {
    fun encode(event: DomainEvent): EncodedEvent =
        when (event) {
            is OrderPlaced -> EncodedEvent("order.placed.v1", Json.encodeToString(payload(event)))
            is OrderPaid -> EncodedEvent("order.paid.v1", Json.encodeToString(payload(event)))
            is OrderCancelled -> EncodedEvent("order.cancelled.v1", Json.encodeToString(payload(event)))
            is PaymentCaptured -> EncodedEvent("payment.captured.v1", Json.encodeToString(payload(event)))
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
