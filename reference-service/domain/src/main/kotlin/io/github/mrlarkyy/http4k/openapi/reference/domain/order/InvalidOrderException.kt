package io.github.mrlarkyy.http4k.openapi.reference.domain.order

/**
 * What a caller asked to order is not a valid order.
 *
 * The [message] is meant for that caller: it says what to correct and names nothing internal.
 */
public class InvalidOrderException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)
