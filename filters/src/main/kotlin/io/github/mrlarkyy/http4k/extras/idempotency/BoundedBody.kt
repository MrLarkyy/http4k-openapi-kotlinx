package io.github.mrlarkyy.http4k.extras.idempotency

import org.http4k.core.Body
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.SequenceInputStream
import java.nio.ByteBuffer

/** A body read up to a limit. */
internal sealed interface BoundedBody {
    /** The whole body as an own copy; the body it was read from may be used up. */
    class Within(
        val bytes: ByteArray,
    ) : BoundedBody

    /** The body is above the limit; [body] still delivers all of it. */
    class TooLarge(
        val body: Body,
    ) : BoundedBody
}

internal fun Body.readUpTo(limit: Int): BoundedBody {
    val knownLength = length
    if (knownLength != null) return if (knownLength > limit) BoundedBody.TooLarge(this) else bounded(payload, limit)

    var failure: IOException? = null
    val prefix =
        try {
            stream.readNBytes(limit + 1)
        } catch (error: IOException) {
            failure = error
            ByteArray(0)
        }
    return when {
        prefix.size > limit -> {
            BoundedBody.TooLarge(Body(SequenceInputStream(ByteArrayInputStream(prefix), stream)))
        }

        prefix.isNotEmpty() -> {
            BoundedBody.Within(prefix)
        }

        // An earlier filter may have used up the stream; the payload then still holds the bytes.
        else -> {
            val drained = payload
            if (failure != null && !drained.hasRemaining()) throw failure
            bounded(drained, limit)
        }
    }
}

private fun bounded(
    payload: ByteBuffer,
    limit: Int,
): BoundedBody {
    val buffer = payload.duplicate()
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    return if (bytes.size > limit) {
        BoundedBody.TooLarge(Body(ByteBuffer.wrap(bytes)))
    } else {
        BoundedBody.Within(bytes)
    }
}
