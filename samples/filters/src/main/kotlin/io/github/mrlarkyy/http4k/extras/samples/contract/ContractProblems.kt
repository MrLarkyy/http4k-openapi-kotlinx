package io.github.mrlarkyy.http4k.extras.samples.contract

// snippet:start contract-problems
import io.github.mrlarkyy.http4k.extras.problem.ProblemErrorResponseRenderer
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.format.KotlinxSerialization
import org.http4k.lens.Query
import org.http4k.lens.int

/** A contract whose own errors, such as a missing `limit` or an unknown path, are problem details. */
fun itemsContract(apiInfo: ApiInfo): HttpHandler {
    val limit = Query.int().required("limit")

    return contract {
        renderer = OpenApi3(apiInfo, KotlinxSerialization, errorResponseRenderer = ProblemErrorResponseRenderer())
        routes +=
            "/items" meta {
                queries += limit
            } bindContract GET to { request: Request -> Response(Status.OK).body("${limit(request)} items") }
    }
}
// snippet:end contract-problems
