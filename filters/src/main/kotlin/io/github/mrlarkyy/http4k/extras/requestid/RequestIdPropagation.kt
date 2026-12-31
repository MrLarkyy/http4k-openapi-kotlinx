package io.github.mrlarkyy.http4k.extras.requestid

import org.http4k.core.Filter
import java.util.UUID

/**
 * Carries the `X-Request-Id` of an incoming request to the handler, the response and outgoing requests.
 *
 * ```kotlin
 * val requestIds = RequestIdPropagation()
 * val inventory = requestIds.client.then(JavaHttpClient())
 * val app = requestIds.server
 *     .then(ProblemDetailsFilter())
 *     .then { request -> inventory(Request(Method.GET, "http://inventory/items")) }
 * ```
 *
 * An id is 1 to `maxLength` characters out of ASCII letters, digits and `- _ . : + / =`. [server] keeps the incoming id
 * if the request has exactly one such header line and replaces anything else with a generated one. The handler reads it
 * from the `X-Request-Id` request header or [current], and the response carries it in the same header.
 * [client] adds the current id to an outgoing request that has no `X-Request-Id` header.
 *
 * Put [server] outside all other filters, such as `ProblemDetailsFilter`, authentication and `IdempotencyFilter`, so
 * that their responses carry the id of their own request. An exception that leaves [server] has no response to carry
 * it.
 *
 * The id is bound to the thread that runs the handler, separately for each instance of this class. Another thread, a
 * coroutine or a response body that is produced lazily does not see it: read [current] while handling and pass it to
 * [withId] there.
 *
 * @param maxLength the longest accepted id
 * @param generate creates the id of a request without a valid one
 * @throws IllegalArgumentException if [maxLength] is not positive
 */
public class RequestIdPropagation(
    private val maxLength: Int = 128,
    private val generate: () -> String = { UUID.randomUUID().toString() },
) {
    init {
        require(maxLength > 0) { "maxLength must be positive, was $maxLength" }
    }

    private val currentId = ThreadLocal<String>()

    /**
     * Binds the id of each incoming request while it is handled and echoes it in the response.
     *
     * A request fails with an [IllegalStateException] if `generate` returns an id that is not accepted.
     */
    public val server: Filter =
        Filter { next ->
            { request ->
                val id = request.headerValues(HEADER).singleOrNull()?.takeIf(::isValid) ?: generated()
                bound(id) { next(request.replaceHeader(HEADER, id)).replaceHeader(HEADER, id) }
            }
        }

    /** Adds the current id to outgoing requests that do not name one themselves. */
    public val client: Filter =
        Filter { next ->
            { request ->
                val id = current()
                next(if (id == null || request.header(HEADER) != null) request else request.header(HEADER, id))
            }
        }

    /** Returns the id bound to this thread, or null outside [server] and [withId]. */
    public fun current(): String? = currentId.get()

    /**
     * Runs [block] with [id] as the current id of this thread and restores the previous one afterwards.
     *
     * With a null [id] there is no current id inside [block], so the result of [current] can be passed on as it is.
     *
     * @throws IllegalArgumentException if [id] is not null and not accepted
     */
    public fun <T> withId(
        id: String?,
        block: () -> T,
    ): T {
        require(id == null || isValid(id)) { "The request id passed to withId is not $accepted" }
        return bound(id, block)
    }

    private fun <T> bound(
        id: String?,
        block: () -> T,
    ): T {
        val previous = currentId.get()
        bind(id)
        try {
            return block()
        } finally {
            bind(previous)
        }
    }

    private fun bind(id: String?) {
        if (id == null) currentId.remove() else currentId.set(id)
    }

    private fun generated(): String {
        val id = generate()
        check(isValid(id)) { "The request id returned by generate is not $accepted" }
        return id
    }

    private val accepted: String
        get() = "1 to $maxLength ASCII letters, digits or - _ . : + / ="

    private fun isValid(id: String): Boolean =
        id.length in 1..maxLength && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in PUNCTUATION }

    private companion object {
        const val HEADER = "X-Request-Id"
        const val PUNCTUATION = "-_.:+/="
    }
}
