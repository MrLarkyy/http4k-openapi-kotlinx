package io.github.mrlarkyy.http4k.extras.idempotency

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class InMemoryIdempotencyStoreTest {
    private val minute = Duration.ofMinutes(1)

    @Test
    fun `a full store drops the oldest stored response`() {
        val store = InMemoryIdempotencyStore(maxEntries = 2)
        store.put("a", "1")
        store.put("b", "2")

        assertIs<ClaimResult.Claimed>(store.claim("c", "f", minute))

        assertEquals("2", store.storedBody("b"))
        assertIs<ClaimResult.Claimed>(store.claim("a", "f", minute))
    }

    @Test
    fun `the byte limit drops older responses and keeps the newest`() {
        val store = InMemoryIdempotencyStore(maxBytes = 10)
        store.put("a", "123456")
        store.put("b", "abcdef")

        assertEquals("abcdef", store.storedBody("b"))
        assertIs<ClaimResult.Claimed>(store.claim("a", "f", minute))
    }

    @Test
    fun `a response above the byte limit is kept as a status without body and headers`() {
        val store = InMemoryIdempotencyStore(maxBytes = 10)
        store.put("a", "12345")

        store.put("b", "12345678901", listOf("x" to "y"))

        val response = assertIs<ClaimResult.Completed>(store.claim("b", "f", minute)).response
        assertEquals(201, response.statusCode)
        assertContentEquals(emptyList(), response.headers)
        assertNull(response.body)
        assertEquals("12345", store.storedBody("a"))
    }

    @Test
    fun `a store full of running claims takes no further claim`() {
        val store = InMemoryIdempotencyStore(maxEntries = 1)
        store.claim("a", "f", minute)

        assertEquals(ClaimResult.StoreFull, store.claim("b", "f", minute))
        assertIs<ClaimResult.InProgress>(store.claim("a", "f", minute))
    }

    @Test
    fun `the late result of an expired claim that was taken over is ignored`() {
        val clock = MutableClock()
        val store = InMemoryIdempotencyStore(clock = clock)
        val old = assertIs<ClaimResult.Claimed>(store.claim("a", "first", minute))
        clock.advance(minute)

        assertIs<ClaimResult.Claimed>(store.claim("a", "second", minute))
        store.complete("a", old.claimId, response("late"), minute)
        store.release("a", old.claimId)

        assertEquals("second", assertIs<ClaimResult.InProgress>(store.claim("a", "third", minute)).fingerprint)
    }

    @Test
    fun `a duration beyond the end of time never expires`() {
        val store = InMemoryIdempotencyStore(clock = MutableClock())
        val forever = Duration.ofSeconds(Long.MAX_VALUE)
        val claim = assertIs<ClaimResult.Claimed>(store.claim("a", "f", forever))
        assertIs<ClaimResult.InProgress>(store.claim("a", "f", minute))

        store.complete("a", claim.claimId, response("kept"), forever)

        assertEquals("kept", store.storedBody("a"))
    }

    private fun response(
        body: String,
        headers: List<Pair<String, String?>> = emptyList(),
    ) = StoredResponse(201, "Created", headers, body.toByteArray())

    private fun InMemoryIdempotencyStore.put(
        key: String,
        body: String,
        headers: List<Pair<String, String?>> = emptyList(),
    ) {
        val claim = assertIs<ClaimResult.Claimed>(claim(key, "f", minute))
        complete(key, claim.claimId, response(body, headers), minute)
    }

    private fun InMemoryIdempotencyStore.storedBody(key: String): String? =
        assertIs<ClaimResult.Completed>(claim(key, "f", minute)).response.body?.decodeToString()
}
