package io.github.mrlarkyy.http4k.openapi.reference.domain.order

import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertFailsWith

class MoneyTest {
    private val eur = Currency.getInstance("EUR")

    @Test
    fun `an amount beyond the range is rejected instead of wrapping around`() {
        val largest = Money(Long.MAX_VALUE, eur)

        assertFailsWith<ArithmeticException> { largest + Money(1, eur) }
        assertFailsWith<ArithmeticException> { largest * 2 }
    }
}
