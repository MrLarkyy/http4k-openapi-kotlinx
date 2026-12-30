// RequestContext is deprecated from http4k 6.x, but the lowest supported versions still raise response-side lens
// failures against it.
@file:Suppress("DEPRECATION")

package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.RequestContext
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.lens.Failure
import org.http4k.lens.LensFailure

/** The client problem for this failure, or null when it is a fault of the server. */
internal fun LensFailure.toClientProblem(): Problem? {
    if (target is Response || target is RequestContext) return null
    val status = if (overall() == Failure.Type.Unsupported) Status.UNSUPPORTED_MEDIA_TYPE else Status.BAD_REQUEST
    // Not message or cause: they can carry parser text.
    return Problem(status, detail = failures.joinToString("; ").ifEmpty { null })
}
