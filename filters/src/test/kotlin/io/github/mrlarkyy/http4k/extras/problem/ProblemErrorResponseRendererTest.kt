package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.contract.ContractRenderer
import org.http4k.contract.ContractRoute
import org.http4k.contract.PathSegments
import org.http4k.contract.Tag
import org.http4k.contract.WebCallback
import org.http4k.contract.bindContract
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.lens.FormField
import org.http4k.lens.Header
import org.http4k.lens.LensFailure
import org.http4k.lens.Query
import org.http4k.lens.Validator
import org.http4k.lens.int
import org.http4k.lens.webForm
import org.http4k.security.Security
import kotlin.test.Test
import kotlin.test.assertEquals

class ProblemErrorResponseRendererTest {
    @Test
    fun `a lens failure in a contract renders the problem of the filter`() {
        val app =
            contract {
                renderer = ProblemContractRenderer()
                routes +=
                    "/items" meta {
                        queries += Query.int().required("limit")
                    } bindContract Method.GET to { _: Request -> Response(Status.OK) }
            }

        val response = app(Request(Method.GET, "/items"))

        assertEquals(Status.BAD_REQUEST, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
        assertEquals(
            """{"type":"about:blank","title":"Bad Request","status":400,"detail":"query 'limit' is required"}""",
            response.bodyString(),
        )
    }

    @Test
    fun `an unknown path in a contract becomes a 404 problem`() {
        val app = contract { renderer = ProblemContractRenderer() }

        val response = app(Request(Method.GET, "/unknown"))

        assertEquals(Status.NOT_FOUND, response.status)
        assertEquals("""{"type":"about:blank","title":"Not Found","status":404}""", response.bodyString())
    }

    @Test
    fun `a response lens failure in a contract behind the filter becomes a 500`() {
        val count = Header.int().required("x-count")
        val api =
            contract {
                renderer = ProblemContractRenderer()
                routes += "/items" bindContract Method.GET to { _: Request -> Response(Status.OK).also { count(it) } }
            }
        val app = ProblemDetailsFilter(onUnhandled = { _, _ -> }).then(api)

        val response = app(Request(Method.GET, "/items"))

        assertEquals(
            """{"type":"about:blank","title":"Internal Server Error","status":500}""",
            response.bodyString(),
        )
    }

    // The renderer gets no request to compare the form with.
    @Test
    fun `a failure on an upstream form in a contract is still reported as the client's`() {
        val token = Body.webForm(Validator.Strict, FormField.required("access_token")).toLens()
        val upstream = Response(Status.OK).header("content-type", "application/x-www-form-urlencoded").body("error=denied")
        val api =
            contract {
                renderer = ProblemContractRenderer()
                routes +=
                    "/items" bindContract Method.GET to { _: Request -> Response(Status.OK).also { token(upstream) } }
            }
        val app = ProblemDetailsFilter().then(api)

        val response = app(Request(Method.GET, "/items"))

        assertEquals(Status.BAD_REQUEST, response.status)
    }

    // Stands in for OpenApi3, whose ApiInfo constructor differs between the supported http4k versions.
    private class ProblemContractRenderer : ContractRenderer {
        private val errors = ProblemErrorResponseRenderer()

        override fun badRequest(lensFailure: LensFailure): Response = errors.badRequest(lensFailure)

        override fun notFound(): Response = errors.notFound()

        override fun description(
            contractRoot: PathSegments,
            security: Security?,
            routes: List<ContractRoute>,
            tags: Set<Tag>,
            webhooks: Map<String, List<WebCallback>>,
        ): Response = Response(Status.OK)
    }
}
