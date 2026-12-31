package io.github.mrlarkyy.http4k.extras.idempotency

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * An [IdempotencyStore] in the memory of one process, bounded by entries and bytes.
 *
 * When it is full, expired entries are dropped first and then the oldest stored responses, so a response can be gone
 * before its time. A running claim is only dropped once it has expired. A response that alone exceeds [maxBytes] is
 * kept without body and headers.
 *
 * ```kotlin
 * val store = InMemoryIdempotencyStore(maxEntries = 1_000)
 * ```
 *
 * @param maxEntries the most running claims and stored responses together
 * @param maxBytes the most bytes of stored bodies and headers together
 * @param clock the time source for expiry
 */
public class InMemoryIdempotencyStore(
    private val maxEntries: Int = 10_000,
    private val maxBytes: Long = 64L * 1024 * 1024,
    private val clock: Clock = Clock.systemUTC(),
) : IdempotencyStore {
    private class Claim(
        val id: String,
        val fingerprint: String,
        val expiresAt: Instant,
    )

    private class Entry(
        val fingerprint: String,
        val response: StoredResponse,
        val bytes: Long,
        val expiresAt: Instant,
    )

    private val lock = ReentrantLock()
    private val claims = LinkedHashMap<String, Claim>()
    private val completed = LinkedHashMap<String, Entry>()
    private var storedBytes = 0L
    private var lastClaimId = 0L

    // No entry expires before this, so a full store is not scanned in vain.
    private var earliestExpiry = Instant.MAX

    init {
        require(maxEntries > 0) { "maxEntries must be positive, was $maxEntries" }
        require(maxBytes > 0) { "maxBytes must be positive, was $maxBytes" }
    }

    override fun claim(
        key: String,
        fingerprint: String,
        claimFor: Duration,
    ): ClaimResult =
        lock.withLock {
            val now = clock.instant()
            completed[key]?.let {
                if (now < it.expiresAt) return ClaimResult.Completed(it.fingerprint, it.response)
                remove(key)
            }
            claims[key]?.let {
                if (now < it.expiresAt) return ClaimResult.InProgress(it.fingerprint)
                claims.remove(key)
            }
            if (!makeRoom(now)) return ClaimResult.StoreFull

            val claim = Claim((++lastClaimId).toString(), fingerprint, expiry(now, claimFor))
            claims[key] = claim
            ClaimResult.Claimed(claim.id)
        }

    override fun complete(
        key: String,
        claimId: String,
        response: StoredResponse,
        keepFor: Duration,
    ) {
        val size = sizeOf(response)
        val tooLarge = size > maxBytes
        val kept =
            if (tooLarge) {
                StoredResponse(response.statusCode, response.statusDescription, emptyList(), null)
            } else {
                response
            }
        lock.withLock {
            val claim = claims[key]?.takeIf { it.id == claimId } ?: return
            claims.remove(key)
            val bytes = if (tooLarge) 0 else size
            completed[key] = Entry(claim.fingerprint, kept, bytes, expiry(clock.instant(), keepFor))
            storedBytes += bytes
            // The new entry is the youngest and fits on its own, so it is never the one dropped.
            while (storedBytes > maxBytes) removeOldest()
        }
    }

    override fun release(
        key: String,
        claimId: String,
    ) {
        lock.withLock {
            if (claims[key]?.id == claimId) claims.remove(key)
        }
    }

    private fun expiry(
        now: Instant,
        duration: Duration,
    ): Instant {
        // A duration that reaches past the last instant means "never expires".
        val expiresAt = if (duration < Duration.between(now, Instant.MAX)) now.plus(duration) else Instant.MAX
        if (expiresAt < earliestExpiry) earliestExpiry = expiresAt
        return expiresAt
    }

    private fun makeRoom(now: Instant): Boolean {
        if (isFull() && now >= earliestExpiry) dropExpired(now)
        while (isFull() && completed.isNotEmpty()) removeOldest()
        return !isFull()
    }

    private fun isFull(): Boolean = claims.size + completed.size >= maxEntries

    private fun dropExpired(now: Instant) {
        claims.values.removeIf { now >= it.expiresAt }
        val entries = completed.values.iterator()
        while (entries.hasNext()) {
            val entry = entries.next()
            if (now >= entry.expiresAt) {
                storedBytes -= entry.bytes
                entries.remove()
            }
        }
        val claimExpiry = claims.values.minOfOrNull { it.expiresAt } ?: Instant.MAX
        val entryExpiry = completed.values.minOfOrNull { it.expiresAt } ?: Instant.MAX
        earliestExpiry = minOf(claimExpiry, entryExpiry)
    }

    private fun removeOldest() {
        val entries = completed.values.iterator()
        storedBytes -= entries.next().bytes
        entries.remove()
    }

    private fun remove(key: String) {
        completed.remove(key)?.let { storedBytes -= it.bytes }
    }

    private fun sizeOf(response: StoredResponse): Long =
        (response.body?.size ?: 0) +
            response.headers.sumOf { (name, value) -> name.length.toLong() + (value?.length ?: 0) }
}
