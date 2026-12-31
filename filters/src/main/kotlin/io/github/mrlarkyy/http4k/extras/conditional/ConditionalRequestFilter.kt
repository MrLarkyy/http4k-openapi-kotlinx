package io.github.mrlarkyy.http4k.extras.conditional

import io.github.mrlarkyy.http4k.extras.problem.Problem
import org.http4k.core.Body
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.etag.ETag
import org.http4k.core.etag.FieldValue
import java.io.IOException

/**
 * Evaluates the `If-Match` and `If-None-Match` preconditions of RFC 9110.
 *
 * ```kotlin
 * val app = ConditionalRequestFilter(currentETag = { request -> items.version(request)?.let { ETag(it, weak = false) } })
 *     .then(handler)
 * ```
 *
 * `GET` and `HEAD` run the handler and judge its response: `If-Match` when the status is 2xx or 304, `If-None-Match`
 * when it is 2xx. Such a response means that a representation exists, so `*` holds with or without an `ETag`, while a
 * list of tags matches only the single well-formed `ETag` of the response. Other responses pass. `POST`, `PUT`,
 * `PATCH` and `DELETE` with one of the two headers ask `currentETag` before the handler. It returns the tag of the
 * representation that exists now, its value without quotes, or null when there is none. Other methods pass.
 *
 * | Request | Precondition | Outcome |
 * |---|---|---|
 * | `GET`, `HEAD` | `If-Match` does not match | 412, the response of the handler is discarded |
 * | `GET`, `HEAD` | `If-None-Match` matches | 304 with the headers of the response except those of its body |
 * | `POST`, `PUT`, `PATCH`, `DELETE` | `If-Match` does not match | 412, the handler does not run |
 * | `POST`, `PUT`, `PATCH`, `DELETE` | `If-None-Match` matches | 412, the handler does not run |
 * | `POST`, `PUT`, `PATCH`, `DELETE` | a header is not `*` or a list of entity tags | 400, the handler does not run |
 * | `GET`, `HEAD` | `If-Match` is not `*` or a list of entity tags | 400, the handler does not run |
 * | `GET`, `HEAD` | `If-None-Match` is not `*` or a list of entity tags | the response of the handler |
 *
 * `If-Match` compares strongly, so a weak tag never matches it, and is evaluated before `If-None-Match`, which compares
 * weakly. A 304 drops the `Content-*` headers that describe the body, `Repr-Digest`, `Transfer-Encoding`, `Trailer`
 * and, if the response has an `ETag`, `Last-Modified`. Errors are problem details (RFC 9457). Date-based conditions such as `If-Unmodified-Since` are left to the handler.
 *
 * **Check, then act:** two writes can both pass `If-Match` before either of them is stored. The write itself has to
 * compare the version atomically, such as `UPDATE ... WHERE version = ?`.
 *
 * Put authentication outside, so that 401 and 403 win over 412, and `EtagSupport` of http4k inside, if used.
 * `IdempotencyFilter` goes outside as well; it stores a 412 and does not compare `If-Match`, so a retry with a newer
 * `If-Match` needs a new idempotency key.
 *
 * @param currentETag returns the tag of the current representation; it must not consume a streamed request body. What it
 * throws propagates, so a `ProblemMapper` can turn it into a 404.
 * @throws IllegalArgumentException while handling a request, if the value of the returned tag is not valid, for
 * example because it includes the quotes
 */
public class ConditionalRequestFilter(
    private val currentETag: (Request) -> ETag?,
) : Filter {
    override fun invoke(next: HttpHandler): HttpHandler =
        { request ->
            when (request.method) {
                Method.GET, Method.HEAD -> read(request, next)
                Method.POST, Method.PUT, Method.PATCH, Method.DELETE -> write(request, next)
                else -> next(request)
            }
        }

    private fun read(
        request: Request,
        next: HttpHandler,
    ): Response {
        val ifMatch =
            field(request, IF_MATCH)?.let { EntityTags.parseList(it) ?: return malformed(request, IF_MATCH) }
        val ifNoneMatch = field(request, IF_NONE_MATCH)?.let(EntityTags::parseList)
        val response = next(request)
        val unchanged = response.status == Status.NOT_MODIFIED
        if ((ifMatch == null && ifNoneMatch == null) || !(response.status.successful || unchanged)) return response
        // A representation exists from here on, so `*` matches it even when it has no usable tag.
        val tag = response.headerValues("etag").singleOrNull()?.let(EntityTags::parseTag)
        return when {
            ifMatch != null && ifMatch != FieldValue.Wildcard && !EntityTags.matchesStrongly(ifMatch, tag) -> {
                discard(response)
                preconditionFailed(request, IF_MATCH)
            }

            !unchanged && ifNoneMatch != null &&
                (ifNoneMatch == FieldValue.Wildcard || EntityTags.matchesWeakly(ifNoneMatch, tag)) -> {
                notModified(response, tagged = tag != null)
            }

            else -> {
                response
            }
        }
    }

    private fun write(
        request: Request,
        next: HttpHandler,
    ): Response {
        val ifMatchField = field(request, IF_MATCH)
        val ifNoneMatchField = field(request, IF_NONE_MATCH)
        if (ifMatchField == null && ifNoneMatchField == null) return next(request)
        val ifMatch: FieldValue? =
            ifMatchField?.let { EntityTags.parseList(it) ?: return malformed(request, IF_MATCH) }
        val ifNoneMatch: FieldValue? =
            ifNoneMatchField?.let { EntityTags.parseList(it) ?: return malformed(request, IF_NONE_MATCH) }
        val current = current(request)
        return when {
            ifMatch != null && !EntityTags.matchesStrongly(ifMatch, current) -> {
                preconditionFailed(request, IF_MATCH)
            }

            ifNoneMatch != null && EntityTags.matchesWeakly(ifNoneMatch, current) -> {
                preconditionFailed(request, IF_NONE_MATCH)
            }

            else -> {
                next(request)
            }
        }
    }

    private fun current(request: Request): ETag? {
        val tag = currentETag(request) ?: return null
        require(EntityTags.isValidValue(tag.value)) {
            "currentETag returned an invalid ETag.value for ${request.method} ${request.uri.path}: " +
                "it must be given without quotes and contain no spaces or control characters"
        }
        return tag
    }

    /** All lines of the header as one list, or null when the request does not have it. */
    private fun field(
        request: Request,
        name: String,
    ): String? =
        request
            .headerValues(name)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(",") { it.orEmpty() }

    private fun notModified(
        response: Response,
        tagged: Boolean,
    ): Response {
        discard(response)
        val dropped = if (tagged) BODY_HEADERS + "last-modified" else BODY_HEADERS
        return Response(Status.NOT_MODIFIED)
            .headers(response.headers.filterNot { it.first.lowercase() in dropped })
    }

    private fun discard(response: Response) {
        // The body is never sent, so nothing else would release its stream.
        try {
            response.body.close()
        } catch (_: IOException) {
            // The answer is already decided and does not depend on the body that failed to close.
        }
    }

    private fun preconditionFailed(
        request: Request,
        header: String,
    ): Response = problem(request, Status.PRECONDITION_FAILED, "The precondition of $header does not hold")

    private fun malformed(
        request: Request,
        header: String,
    ): Response = problem(request, Status.BAD_REQUEST, "$header is not * or a list of entity tags")

    private fun problem(
        request: Request,
        status: Status,
        detail: String,
    ): Response {
        val response = Problem(status, detail = detail).toResponse()
        return if (request.method == Method.HEAD) response.body(Body.EMPTY) else response
    }

    private companion object {
        const val IF_MATCH = "If-Match"
        const val IF_NONE_MATCH = "If-None-Match"
        val BODY_HEADERS =
            setOf(
                "content-type",
                "content-length",
                "content-encoding",
                "content-language",
                "content-range",
                "content-disposition",
                "content-digest",
                "repr-digest",
                "transfer-encoding",
                "trailer",
            )
    }
}
