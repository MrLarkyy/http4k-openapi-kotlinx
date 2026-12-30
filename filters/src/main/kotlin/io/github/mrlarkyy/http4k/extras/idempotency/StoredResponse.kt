package io.github.mrlarkyy.http4k.extras.idempotency

/**
 * A response as an [IdempotencyStore] keeps it for replay.
 *
 * The content of [body] must not be modified after the response was handed over.
 *
 * @property statusCode the status code
 * @property statusDescription the status reason phrase
 * @property headers the headers in their original order; a name can occur more than once
 * @property body the body, or null when it was too large to keep
 */
public class StoredResponse(
    public val statusCode: Int,
    public val statusDescription: String,
    public val headers: List<Pair<String, String?>>,
    public val body: ByteArray?,
)
