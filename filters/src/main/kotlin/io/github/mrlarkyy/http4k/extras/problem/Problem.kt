package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Uri

/**
 * A problem details object as defined by RFC 9457.
 *
 * ```kotlin
 * val response = Problem(Status.NOT_FOUND, detail = "No item 42").toResponse()
 * ```
 *
 * @property status the response status, written as the `status` member
 * @property title a short summary of the problem type
 * @property type the URI identifying the problem type
 * @property detail an explanation of this occurrence, omitted when null
 * @property instance the URI identifying this occurrence, omitted when null
 */
public data class Problem(
    val status: Status,
    val title: String = status.description,
    val type: Uri = Uri.of("about:blank"),
    val detail: String? = null,
    val instance: Uri? = null,
) {
    /** Renders this problem as an `application/problem+json` response with [status]. */
    public fun toResponse(): Response =
        Response(status)
            .header("content-type", "application/problem+json")
            .body(toJson())
}
