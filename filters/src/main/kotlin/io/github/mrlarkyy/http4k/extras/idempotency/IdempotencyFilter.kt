package io.github.mrlarkyy.http4k.extras.idempotency

import io.github.mrlarkyy.http4k.extras.problem.Problem
import org.http4k.core.Body
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import java.nio.ByteBuffer

/**
 * Runs a request with an `Idempotency-Key` header once and replays its response to repeats.
 *
 * The key is 1 to [IdempotencyOptions.maxKeyLength] visible ASCII characters without quotes and backslashes,
 * optionally surrounded by one pair of quotes. Keys of different clients are independent. The filter answers with
 * problem details (RFC 9457):
 *
 * - 400 for an invalid or repeated header, or a missing one if [IdempotencyOptions.required]
 * - 413 for a request body above [IdempotencyOptions.maxRequestBytes]
 * - 422 when the key was used for another method, host, path, query, content type or body
 * - 409 with `Retry-After` while the first request is running
 * - 409 without `Retry-After` when the first response was too large to keep
 * - 503 when the store is full of running requests
 *
 * ```kotlin
 * // `principal` reads what your authentication filter established and fails when there is none. A header the caller
 * // chooses is not an identity: it would let one client read the stored responses of another.
 * val app = authentication
 *     .then(IdempotencyFilter(clientOf = { principal(it) }))
 *     .then(handler)
 * ```
 *
 * Anything else the response depends on belongs into `clientOf`, such as a tenant header, or the
 * `X-Forwarded-Host` of a proxy that rewrites `Host`.
 *
 * Place it after authentication and rate limiting; it works inside and outside a `ProblemDetailsFilter`. A handler
 * that throws or returns a response that is not storable frees the key, so effects it had before can happen again on a
 * retry. [IdempotencyOptions.claimFor] must exceed the slowest handler, or a repeat can run beside it. A streamed
 * response is read up to [IdempotencyOptions.maxResponseBytes] before it is sent. A full store can forget a response
 * before [IdempotencyOptions.keepFor] is over.
 *
 * @param clientOf identifies the authenticated client of a request
 * @param store keeps keys and responses
 * @param options limits and behaviour
 */
public class IdempotencyFilter(
    private val clientOf: (Request) -> String,
    private val store: IdempotencyStore = InMemoryIdempotencyStore(),
    private val options: IdempotencyOptions = IdempotencyOptions(),
) : Filter {
    override fun invoke(next: HttpHandler): HttpHandler = { request -> handle(request, next) }

    private fun handle(
        request: Request,
        next: HttpHandler,
    ): Response {
        if (request.method !in options.methods) return next(request)
        val headers = request.headerValues(KEY_HEADER)
        if (headers.isEmpty() && !options.required) return next(request)
        val key =
            headers.singleOrNull()?.let(::parseKey)
                ?: return problem(
                    Status.BAD_REQUEST,
                    "Exactly one $KEY_HEADER header with 1 to ${options.maxKeyLength} visible ASCII characters " +
                        "except quotes and backslashes is expected",
                )
        val body =
            request.body.readUpTo(options.maxRequestBytes) as? BoundedBody.Within
                ?: return problem(
                    Status.REQUEST_ENTITY_TOO_LARGE,
                    "A request with an $KEY_HEADER is limited to ${options.maxRequestBytes} bytes",
                )

        val replayable = request.body(Body(ByteBuffer.wrap(body.bytes)))
        val storeKey = RequestFingerprint.storeKey(clientOf(replayable), key)
        val fingerprint = RequestFingerprint.of(replayable, body.bytes)
        return when (val claim = store.claim(storeKey, fingerprint, options.claimFor)) {
            is ClaimResult.Claimed -> {
                execute(next, replayable, storeKey, claim.claimId)
            }

            is ClaimResult.InProgress -> {
                if (claim.fingerprint == fingerprint) {
                    problem(Status.CONFLICT, "A request with this $KEY_HEADER is still running")
                        .header("retry-after", "1")
                } else {
                    otherRequest()
                }
            }

            is ClaimResult.Completed -> {
                if (claim.fingerprint == fingerprint) replay(claim.response) else otherRequest()
            }

            ClaimResult.StoreFull -> {
                problem(Status.SERVICE_UNAVAILABLE, "Too many requests are running")
            }
        }
    }

    private fun parseKey(header: String): String? {
        val quoted = header.length >= 2 && header.first() == '"' && header.last() == '"'
        val key = if (quoted) header.substring(1, header.length - 1) else header
        val valid =
            key.length in 1..options.maxKeyLength && key.all { it in '!'..'~' && it != '"' && it != '\\' }
        return key.takeIf { valid }
    }

    private fun execute(
        next: HttpHandler,
        request: Request,
        storeKey: String,
        claimId: String,
    ): Response {
        val (response, stored) =
            try {
                val response = next(request)
                if (options.storable(response)) capture(response) else response to null
            } catch (failure: Throwable) {
                release(storeKey, claimId, failure)
                throw failure
            }
        // Outside the try: after a successful handler a failing store must not free the key.
        if (stored == null) {
            store.release(storeKey, claimId)
        } else {
            store.complete(storeKey, claimId, stored, options.keepFor)
        }
        return response
    }

    private fun release(
        storeKey: String,
        claimId: String,
        cause: Throwable,
    ) {
        try {
            store.release(storeKey, claimId)
        } catch (releaseFailure: Throwable) {
            if (releaseFailure !== cause) cause.addSuppressed(releaseFailure)
        }
    }

    /** The response to pass on, its body still unread by the caller, and what to store of it. */
    private fun capture(response: Response): Pair<Response, StoredResponse> {
        val read = response.body.readUpTo(options.maxResponseBytes)
        val bytes = (read as? BoundedBody.Within)?.bytes
        val body =
            when (read) {
                is BoundedBody.Within -> Body(ByteBuffer.wrap(read.bytes))
                is BoundedBody.TooLarge -> read.body
            }
        val stored = StoredResponse(response.status.code, response.status.description, response.headers, bytes)
        return response.body(body) to stored
    }

    private fun replay(stored: StoredResponse): Response {
        val body =
            stored.body
                ?: return problem(
                    Status.CONFLICT,
                    "This request was already processed; its response was too large to keep",
                )
        return Response(Status(stored.statusCode, stored.statusDescription))
            .headers(stored.headers)
            .body(Body(ByteBuffer.wrap(body)))
    }

    private fun otherRequest(): Response = problem(Status.UNPROCESSABLE_ENTITY, "This $KEY_HEADER was used for a different request")

    private fun problem(
        status: Status,
        detail: String,
    ): Response = Problem(status, detail = detail).toResponse()
}

private const val KEY_HEADER = "Idempotency-Key"
