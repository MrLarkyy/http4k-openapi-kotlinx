package io.github.mrlarkyy.http4k.openapi.reference.domain.order

private const val MAX_SKU_LENGTH = 64

/** [quantity] units of the article [sku], each costing [unitPrice]. */
public data class OrderLine(
    val sku: String,
    val quantity: Int,
    val unitPrice: Money,
) {
    init {
        require(sku.isNotBlank()) { "OrderLine.sku must not be blank" }
        require(sku.length <= MAX_SKU_LENGTH) {
            "OrderLine.sku must have at most $MAX_SKU_LENGTH characters, had ${sku.length}"
        }
        // Postgres cannot store NUL, and no article number has any other control character.
        require(sku.none { it.isISOControl() }) { "OrderLine.sku must not contain control characters" }
        require(quantity > 0) { "OrderLine.quantity must be positive, was $quantity" }
    }

    /** Price of the whole line. */
    val total: Money
        get() = unitPrice * quantity
}
