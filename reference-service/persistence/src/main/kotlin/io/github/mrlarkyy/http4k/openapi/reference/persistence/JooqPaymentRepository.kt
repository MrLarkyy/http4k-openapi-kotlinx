package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.Payment
import io.github.mrlarkyy.http4k.openapi.reference.domain.payment.PaymentId
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.PaymentRepository
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.PAYMENT
import org.jooq.DSLContext
import java.time.ZoneOffset
import java.util.Currency

internal class JooqPaymentRepository(
    private val context: DSLContext,
) : PaymentRepository {
    override fun add(payment: Payment) {
        context
            .insertInto(PAYMENT)
            .set(PAYMENT.ID, payment.id.value)
            .set(PAYMENT.ORDER_ID, payment.orderId.value)
            .set(PAYMENT.AMOUNT_MINOR, payment.amount.minorUnits)
            .set(PAYMENT.CURRENCY, payment.amount.currency.currencyCode)
            .set(PAYMENT.CAPTURED_AT, payment.capturedAt.atOffset(ZoneOffset.UTC))
            .execute()
    }

    override fun findByOrder(orderId: OrderId): Payment? {
        val row = context.selectFrom(PAYMENT).where(PAYMENT.ORDER_ID.eq(orderId.value)).fetchOne() ?: return null
        val amount = Money(row.amountMinor, Currency.getInstance(row.currency))
        return Payment(PaymentId(row.id), orderId, amount, row.capturedAt.toInstant())
    }
}
