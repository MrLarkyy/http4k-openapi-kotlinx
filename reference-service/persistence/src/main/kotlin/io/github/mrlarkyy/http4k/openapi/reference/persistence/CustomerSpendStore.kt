package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.CONSUMED_EVENT
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.CUSTOMER_SPEND
import org.jooq.SQLDialect
import org.jooq.exception.DataAccessException
import org.jooq.impl.DSL
import java.util.UUID
import javax.sql.DataSource

private const val NUMERIC_VALUE_OUT_OF_RANGE = "22003"

/** What each customer paid, counted once per event. */
public class CustomerSpendStore(
    dataSource: DataSource,
) {
    private val context = DSL.using(dataSource, SQLDialect.POSTGRES)

    /**
     * Adds one paid order over [amount] to the total of [customerId], unless [consumer] already counted [eventId].
     * Returns whether it was added.
     *
     * @throws SpendOutOfRangeException if the total would no longer fit; nothing is stored then
     */
    public fun addPaidOrder(
        consumer: String,
        eventId: UUID,
        customerId: CustomerId,
        amount: Money,
    ): Boolean =
        try {
            countOnce(consumer, eventId, customerId, amount)
        } catch (e: DataAccessException) {
            if (e.sqlState() != NUMERIC_VALUE_OUT_OF_RANGE) throw e
            throw SpendOutOfRangeException(customerId, amount.currency, e)
        }

    private fun countOnce(
        consumer: String,
        eventId: UUID,
        customerId: CustomerId,
        amount: Money,
    ): Boolean =
        context.transactionResult { configuration ->
            val transaction = configuration.dsl()
            val inserted =
                transaction
                    .insertInto(CONSUMED_EVENT)
                    .set(CONSUMED_EVENT.CONSUMER, consumer)
                    .set(CONSUMED_EVENT.EVENT_ID, eventId)
                    .onConflictDoNothing()
                    .execute()
            if (inserted == 0) return@transactionResult false
            transaction
                .insertInto(CUSTOMER_SPEND)
                .set(CUSTOMER_SPEND.CUSTOMER_ID, customerId.value)
                .set(CUSTOMER_SPEND.CURRENCY, amount.currency.currencyCode)
                .set(CUSTOMER_SPEND.PAID_ORDERS, 1L)
                .set(CUSTOMER_SPEND.TOTAL_MINOR, amount.minorUnits)
                .onConflict(CUSTOMER_SPEND.CUSTOMER_ID, CUSTOMER_SPEND.CURRENCY)
                .doUpdate()
                .set(CUSTOMER_SPEND.PAID_ORDERS, CUSTOMER_SPEND.PAID_ORDERS.plus(1L))
                .set(CUSTOMER_SPEND.TOTAL_MINOR, CUSTOMER_SPEND.TOTAL_MINOR.plus(amount.minorUnits))
                .execute()
            true
        }
}
