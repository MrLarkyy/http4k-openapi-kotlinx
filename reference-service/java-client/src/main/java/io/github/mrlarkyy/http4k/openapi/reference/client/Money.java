package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.Objects;

/**
 * An amount in the minor units of a currency, for example cents.
 *
 * @param minorUnits the amount
 * @param currency the ISO 4217 code of the currency
 */
public record Money(long minorUnits, String currency) {
    public Money {
        Objects.requireNonNull(currency, "Money.currency");
    }
}
