package io.github.mrlarkyy.http4k.extras.idempotency

import java.time.Duration

/**
 * Where idempotency keys and their responses are kept. Implement it to share them between instances of a service.
 *
 * A key is either unknown, claimed (a request is running) or completed (a response is stored). Implementations must be
 * safe to call from many threads, and [claim] must be atomic: of concurrent claims of an unknown key exactly one gets
 * [ClaimResult.Claimed]. Keys, fingerprints and claim ids are short ASCII strings.
 *
 * ```kotlin
 * class LoggingStore(private val delegate: IdempotencyStore) : IdempotencyStore by delegate {
 *     override fun claim(key: String, fingerprint: String, claimFor: Duration): ClaimResult =
 *         delegate.claim(key, fingerprint, claimFor).also { println(it) }
 * }
 * ```
 */
public interface IdempotencyStore {
    /**
     * Claims [key] for a request with [fingerprint] if the key is unknown, its stored response has expired or its
     * claim is older than the duration it was made for. Otherwise reports the state of the key and changes nothing.
     */
    public fun claim(
        key: String,
        fingerprint: String,
        claimFor: Duration,
    ): ClaimResult

    /**
     * Stores [response] for [keepFor], if [claimId] is still the current claim of [key]; does nothing otherwise.
     * A store may keep a response without its body and headers (`body = null`) when it is too large.
     *
     * If this throws, [IdempotencyFilter] does not release the claim, because the handler has already run: the caller
     * gets the error instead of the response, and repeats are answered as still running until the claim expires. After
     * that a repeat runs the handler again.
     */
    public fun complete(
        key: String,
        claimId: String,
        response: StoredResponse,
        keepFor: Duration,
    )

    /** Forgets the claim so that the key can be used again, if [claimId] is still current; does nothing otherwise. */
    public fun release(
        key: String,
        claimId: String,
    )
}
