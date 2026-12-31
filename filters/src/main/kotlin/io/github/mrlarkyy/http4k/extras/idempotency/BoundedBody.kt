package io.github.mrlarkyy.http4k.extras.idempotency

import org.http4k.core.Body
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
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

    val input = stream
    // Not readNBytes: it does not tell whether bytes were lost when it throws.
    val collected = ByteArrayOutputStream()
    var failure: IOException? = null
    try {
        input.copyUpTo(collected, limit + 1)
    } catch (error: IOException) {
        if (collected.size() > 0) {
            // What was read is gone from the stream, so the payload would be a truncated body.
            try {
                input.close()
            } catch (closeFailure: IOException) {
                if (closeFailure !== error) error.addSuppressed(closeFailure)
            }
            throw error
        }
        failure = error
    }
    val prefix = collected.toByteArray()
    return when {
        prefix.size > limit -> {
            BoundedBody.TooLarge(Body(SequenceInputStream(ByteArrayInputStream(prefix), input)))
        }

        prefix.isNotEmpty() -> {
            input.closeAfterReading()
            BoundedBody.Within(prefix)
        }

        // An earlier filter may have used up the stream; the payload then still holds the bytes.
        else -> {
            val drained = payload
            input.closeAfterReading()
            if (failure != null && !drained.hasRemaining()) throw failure
            bounded(drained, limit)
        }
    }
}

private fun InputStream.copyUpTo(
    target: ByteArrayOutputStream,
    count: Int,
) {
    val chunk = ByteArray(minOf(count, CHUNK_BYTES))
    while (target.size() < count) {
        val read = read(chunk, 0, minOf(chunk.size, count - target.size()))
        if (read < 0) return
        target.write(chunk, 0, read)
    }
}

private fun InputStream.closeAfterReading() {
    try {
        close()
    } catch (_: IOException) {
        // Every byte is already read; failing now would discard a complete body.
    }
}

private const val CHUNK_BYTES = 8192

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
