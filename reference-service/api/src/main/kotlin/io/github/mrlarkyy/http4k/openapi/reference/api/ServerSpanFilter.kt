package io.github.mrlarkyy.http4k.openapi.reference.api

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request

/**
 * The SERVER span of a request, continuing the trace of its `traceparent` header. It carries method, route template and
 * status only: http4k's own span filter also records the client address and the user agent.
 */
internal class ServerSpanFilter(
    openTelemetry: OpenTelemetry,
) : Filter {
    private val tracer = openTelemetry.getTracer("io.github.mrlarkyy.http4k.openapi.reference.api")
    private val propagator = W3CTraceContextPropagator.getInstance()

    override fun invoke(next: HttpHandler): HttpHandler =
        { request ->
            val method = request.method.name
            val route = routeTemplate(request)
            val builder =
                tracer
                    .spanBuilder(if (route == null) method else "$method $route")
                    .setSpanKind(SpanKind.SERVER)
                    .setParent(propagator.extract(Context.root(), request, RequestGetter))
                    .setAttribute("http.request.method", method)
            if (route != null) builder.setAttribute("http.route", route)
            val span = builder.startSpan()
            try {
                val response = span.makeCurrent().use { next(request) }
                span.setAttribute("http.response.status_code", response.status.code.toLong())
                if (response.status.serverError) span.setStatus(StatusCode.ERROR)
                response
            } catch (failure: Throwable) {
                span.setStatus(StatusCode.ERROR)
                span.setAttribute("error.type", failure.javaClass.name)
                throw failure
            } finally {
                span.end()
            }
        }

    // Only traceparent is read: a caller's tracestate can hold anything, and it would be exported with the span.
    private object RequestGetter : TextMapGetter<Request> {
        @Suppress("OVERRIDE_DEPRECATION")
        override fun keys(carrier: Request): Iterable<String> = listOf("traceparent")

        override fun get(
            carrier: Request?,
            key: String,
        ): String? = carrier?.takeIf { key == "traceparent" }?.header(key)
    }
}
