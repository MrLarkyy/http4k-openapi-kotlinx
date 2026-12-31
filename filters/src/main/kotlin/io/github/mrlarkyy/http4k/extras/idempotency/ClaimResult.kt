package io.github.mrlarkyy.http4k.extras.idempotency

/** The outcome of [IdempotencyStore.claim]. */
public sealed interface ClaimResult {
    /**
     * The caller now owns the key and has to complete or release it.
     *
     * @property claimId identifies this claim; a later claim of the same key gets a different one
     */
    public class Claimed(
        public val claimId: String,
    ) : ClaimResult

    /**
     * Another claim of the key is still running.
     *
     * @property fingerprint the fingerprint that claim was made with
     */
    public class InProgress(
        public val fingerprint: String,
    ) : ClaimResult

    /**
     * The key already has a response.
     *
     * @property fingerprint the fingerprint of the request that produced the response
     * @property response the stored response
     */
    public class Completed(
        public val fingerprint: String,
        public val response: StoredResponse,
    ) : ClaimResult

    /** The store has no room for another claim. */
    public data object StoreFull : ClaimResult
}
