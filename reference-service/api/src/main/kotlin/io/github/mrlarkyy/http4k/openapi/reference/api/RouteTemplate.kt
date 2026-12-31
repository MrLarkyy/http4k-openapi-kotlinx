package io.github.mrlarkyy.http4k.openapi.reference.api

import org.http4k.core.Request
import org.http4k.routing.RoutedMessage

/** The template of the matched route with one leading slash, or `null`. Telemetry never carries the raw path. */
internal fun routeTemplate(request: Request): String? = (request as? RoutedMessage)?.let { "/" + it.xUriTemplate.toString().trimStart('/') }
