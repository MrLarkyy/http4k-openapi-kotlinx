package io.github.mrlarkyy.http4k.extras.idempotency

import org.http4k.core.Method
import org.http4k.core.Response
import java.time.Duration

/**
 * Settings of an [IdempotencyFilter].
 *
 * ```kotlin
 * val options = IdempotencyOptions(required = true, keepFor = Duration.ofHours(1))
 * ```
 *
 * @property methods the request methods the filter covers
 * @property required whether a covered request without a key is rejected
 * @property maxKeyLength the longest accepted key
 * @property maxRequestBytes the largest accepted request body of a request with a key
 * @property maxResponseBytes the largest response body that is stored for replay
 * @property claimFor how long a running request holds its key; must exceed the slowest handler
 * @property keepFor how long a response is replayed
 * @property storable whether a response is stored; a response that is not frees the key. By default every status below
 * 500 except 408, 425 and 429
 */
public data class IdempotencyOptions(
    val methods: Set<Method> = setOf(Method.POST, Method.PUT, Method.PATCH, Method.DELETE),
    val required: Boolean = false,
    val maxKeyLength: Int = 255,
    val maxRequestBytes: Int = 1024 * 1024,
    val maxResponseBytes: Int = 64 * 1024,
    val claimFor: Duration = Duration.ofMinutes(5),
    val keepFor: Duration = Duration.ofHours(24),
    val storable: (Response) -> Boolean = ::isFinal,
) {
    init {
        require(maxKeyLength > 0) { "maxKeyLength must be positive, was $maxKeyLength" }
        require(maxRequestBytes in 1..<Int.MAX_VALUE) {
            "maxRequestBytes must be positive and below Int.MAX_VALUE, was $maxRequestBytes"
        }
        require(maxResponseBytes in 1..<Int.MAX_VALUE) {
            "maxResponseBytes must be positive and below Int.MAX_VALUE, was $maxResponseBytes"
        }
        require(claimFor > Duration.ZERO) { "claimFor must be positive, was $claimFor" }
        require(keepFor > Duration.ZERO) { "keepFor must be positive, was $keepFor" }
    }
}

// Request Timeout, Too Early and Too Many Requests ask the client to try again.
private val transientStatusCodes: Set<Int> = setOf(408, 425, 429)

private fun isFinal(response: Response): Boolean = response.status.code < 500 && response.status.code !in transientStatusCodes
