package io.github.mrlarkyy.http4k.openapi.reference.api

import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyOptions
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyStore
import io.github.mrlarkyy.http4k.extras.idempotency.InMemoryIdempotencyStore
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import io.github.mrlarkyy.http4k.extras.problem.ProblemErrorResponseRenderer
import io.github.mrlarkyy.http4k.extras.requestid.RequestIdPropagation
import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.opentelemetry.api.OpenTelemetry
import org.http4k.contract.contract
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.then
import org.http4k.filter.OpenTelemetry2xMetrics
import org.http4k.filter.ServerFilters
import org.http4k.format.KotlinxSerialization

// A maximal order of 100 lines is about 48 KiB.
private const val MAX_REQUEST_BYTES = 64 * 1024

// There is no authentication, so all callers are one client and share the key space.
private const val ANONYMOUS_CLIENT = "anonymous"

/**
 * The HTTP API of the order service; its OpenAPI 3.1 document is served at `/openapi.json`.
 *
 * Every POST needs an `Idempotency-Key` header and a body of at most 64 KiB. Errors are problem details and every
 * response carries an `X-Request-Id`. There is no authentication: callers share one idempotency key space.
 *
 * @param idempotencyStore keeps the keys; the default is in memory, so keys are lost on restart and not shared between
 * instances
 * @param openTelemetry receives a server span and the request duration of every request, by route template
 */
public fun referenceApi(
    placeOrder: PlaceOrder,
    findOrder: FindOrder,
    cancelOrder: CancelOrder,
    payOrder: PayOrder,
    findPayment: FindPayment,
    idempotencyStore: IdempotencyStore = InMemoryIdempotencyStore(),
    openTelemetry: OpenTelemetry = OpenTelemetry.noop(),
): HttpHandler {
    val api =
        contract {
            renderer =
                OpenApi3(
                    ApiInfo(
                        "Reference order service",
                        "1.0.0",
                        "Places, cancels and pays orders. Errors are problem details (RFC 9457) and every response " +
                            "carries an X-Request-Id.",
                    ),
                    KotlinxSerialization,
                    apiRenderer = KotlinxApiRenderer(KotlinxSerialization),
                    errorResponseRenderer = ProblemErrorResponseRenderer(),
                    version = OpenApiVersion._3_1_0,
                )
            descriptionPath = "/openapi.json"
            routes += orderRoutes(placeOrder, findOrder, cancelOrder)
            routes += paymentRoutes(payOrder, findPayment)
        }
    val idempotency =
        IdempotencyFilter(
            clientOf = { ANONYMOUS_CLIENT },
            store = idempotencyStore,
            options =
                IdempotencyOptions(
                    methods = setOf(Method.POST),
                    required = true,
                    maxRequestBytes = MAX_REQUEST_BYTES,
                ),
        )
    val meter = openTelemetry.getMeter("io.github.mrlarkyy.http4k.openapi.reference.api")
    return RequestIdPropagation()
        .server
        .then(ServerSpanFilter(openTelemetry))
        .then(AccessLogFilter)
        .then(ServerFilters.OpenTelemetry2xMetrics.RequestDuration(meter))
        .then(ProblemDetailsFilter(apiProblems, UnhandledErrorLog))
        .then(EmptyErrorFilter)
        .then(idempotency)
        .then(api)
}
