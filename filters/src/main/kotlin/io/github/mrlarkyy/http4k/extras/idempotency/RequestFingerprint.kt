package io.github.mrlarkyy.http4k.extras.idempotency

import org.http4k.core.Request
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

/** Digests that stand for a request and its key, so that a store never sees credentials or bodies. */
internal object RequestFingerprint {
    fun of(
        request: Request,
        body: ByteArray,
    ): String =
        sha256(
            request.method.name.toByteArray(),
            // An absolute request target wins over the Host header.
            request.uri.authority
                .ifEmpty { request.header("host").orEmpty() }
                .lowercase()
                .toByteArray(),
            request.uri.path.toByteArray(),
            request.uri.query.toByteArray(),
            request.header("content-type").orEmpty().toByteArray(),
            body,
        )

    fun storeKey(
        client: String,
        key: String,
    ): String = sha256(client.toByteArray(), key.toByteArray())

    private fun sha256(vararg parts: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach {
            // The length keeps ("ab", "c") apart from ("a", "bc").
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(it.size).array())
            digest.update(it)
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}
