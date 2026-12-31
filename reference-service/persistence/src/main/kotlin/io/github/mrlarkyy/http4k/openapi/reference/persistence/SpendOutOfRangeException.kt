package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import java.util.Currency

/** The total of [customerId] in [currency] cannot grow by the amount, so no retry can add it. */
public class SpendOutOfRangeException(
    customerId: CustomerId,
    currency: Currency,
    cause: Throwable,
) : RuntimeException(
        "The total of customer ${customerId.value} in $currency would exceed the largest storable amount",
        cause,
    )
