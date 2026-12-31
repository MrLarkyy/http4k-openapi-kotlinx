package io.github.mrlarkyy.http4k.openapi.reference.messaging

/** The outbox ids of the acknowledged events of a batch, and the first [failure] if it stopped early. */
internal data class BatchOutcome(
    val acknowledged: List<Long>,
    val failure: PublishFailure? = null,
)
