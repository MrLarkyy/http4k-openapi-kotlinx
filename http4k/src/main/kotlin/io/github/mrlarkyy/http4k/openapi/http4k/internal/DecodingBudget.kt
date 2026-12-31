package io.github.mrlarkyy.http4k.openapi.http4k.internal

/**
 * How many more JSON elements may be decoded to read the defaults from all examples of one class, because that happens
 * inside the server of the user. The number of decodings alone is no bound: each decodes the whole example. It is not
 * thread-safe.
 */
internal class DecodingBudget(
    private var left: Long = MAX_ELEMENTS,
) {
    /** Whether a decoding was refused, so that what the others showed is incomplete. */
    var isSpent: Boolean = false
        private set

    /** Takes [elements] from the budget, or returns false when it does not have as many. */
    fun spend(elements: Long): Boolean {
        if (elements > left) isSpent = true
        if (!isSpent) left -= elements
        return !isSpent
    }

    private companion object {
        const val MAX_ELEMENTS = 2_000_000L
    }
}
