package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import java.util.Currency

/**
 * A non-negative amount in the minor units of [currency], for example cents.
 *
 * Arithmetic is exact: a result that does not fit a [Long] throws [ArithmeticException].
 */
public data class Money(
    val minorUnits: Long,
    val currency: Currency,
) {
    init {
        require(minorUnits >= 0) { "Money.minorUnits must not be negative, was $minorUnits" }
    }

    /** Sum of two amounts of the same currency. */
    public operator fun plus(other: Money): Money {
        require(currency == other.currency) { "Cannot add ${other.currency} to $currency" }
        return copy(minorUnits = Math.addExact(minorUnits, other.minorUnits))
    }

    /** This amount [quantity] times. */
    public operator fun times(quantity: Int): Money = copy(minorUnits = Math.multiplyExact(minorUnits, quantity.toLong()))
}
