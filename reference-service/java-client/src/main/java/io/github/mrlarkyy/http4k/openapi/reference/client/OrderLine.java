package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.Objects;

/**
 * Units of one article.
 *
 * @param sku the article
 * @param quantity how many units
 * @param unitPrice the price of one unit
 */
public record OrderLine(String sku, int quantity, Money unitPrice) {
    public OrderLine {
        Objects.requireNonNull(sku, "OrderLine.sku");
        Objects.requireNonNull(unitPrice, "OrderLine.unitPrice");
    }
}
