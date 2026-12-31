package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.ContentType
import org.http4k.core.Request
import org.http4k.core.Status
import org.http4k.lens.Failure
import org.http4k.lens.Header
import org.http4k.lens.LensFailure
import org.http4k.lens.WebForm

/**
 * The client problem for this failure, or null when it is a fault of the server. [request] is the one being served,
 * where the caller has it.
 */
internal fun LensFailure.toClientProblem(request: Request? = null): Problem? {
    val unsupported = overall() == Failure.Type.Unsupported
    if (!isOnRequest(unsupported, request)) return null
    val status = if (unsupported) Status.UNSUPPORTED_MEDIA_TYPE else Status.BAD_REQUEST
    // Not message or cause: they can carry parser text.
    return Problem(status, detail = failures.joinToString("; ").ifEmpty { null })
}

private fun LensFailure.isOnRequest(
    unsupported: Boolean,
    request: Request?,
): Boolean =
    when (val source = target) {
        // A String is a path segment.
        is Request, is WebForm, is String -> true

        // Content negotiation reports only the content type it got, or nothing when there was none. Another type than
        // the request's was therefore read from some other message, such as an upstream response.
        is ContentType, null -> unsupported && (request == null || source == Header.CONTENT_TYPE(request))

        // By name: http4k-multipart is not a dependency of this library.
        else -> source.javaClass.name == "org.http4k.lens.MultipartForm"
    }
