package io.github.mrlarkyy.http4k.extras.samples

// snippet:start conditional-requests
import io.github.mrlarkyy.http4k.extras.conditional.ConditionalRequestFilter
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.etag.ETag
import org.http4k.core.then

/** One item that is read with `GET` and replaced with `PUT`, both guarded by its [version]. */
fun conditionalItem(
    version: () -> String,
    save: (String) -> Unit,
): HttpHandler =
    ConditionalRequestFilter { ETag(version(), weak = false) }
        .then { request ->
            // A real store compares the version in the write itself.
            if (request.method == Method.PUT) save(request.bodyString())
            Response(Status.OK).header("ETag", "\"${version()}\"")
        }
// snippet:end conditional-requests
