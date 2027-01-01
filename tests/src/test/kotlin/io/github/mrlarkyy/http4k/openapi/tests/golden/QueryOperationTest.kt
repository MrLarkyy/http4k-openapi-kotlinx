package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test
import kotlin.test.assertEquals

/** OpenAPI 3.2 has `query` operations; http4k 6.0.0.0, the lowest matrix entry, has neither. */
@EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
class QueryOperationTest {
    @Serializable
    data class Filter(
        val text: String,
    )

    @Test
    fun `two examples of one type in a query operation give the schema of that type`() {
        val document = ContractFixtures.render(OpenApiSpec.V3_2, listOf(search()), KotlinxApiRenderer(KotlinxSerialization))

        OpenApiValidator.validate(OpenApiSpec.V3_2, document)
        val operation = Json.parseToJsonElement(document).at("paths", "/search", "query")
        val filter = Json.parseToJsonElement(BodyValidation.component("Filter"))
        assertEquals(filter, operation.at("requestBody", "content", "application/json", "schema"))
        assertEquals(filter, operation.at("responses", "200", "content", "application/json", "schema"))
    }

    private fun search(): ContractRoute {
        val filter = Body.auto<Filter>().toLens()
        return "/search" meta {
            description = "Searches with a filter."
            receiving(filter to Filter("a"))
            receiving(filter to Filter("b"))
            returning(OK, filter to Filter("a"))
            returning(OK, filter to Filter("b"))
            // By name, as the lowest http4k that the tests compile against does not have it.
        } bindContract Method.valueOf("QUERY") to { _: Request -> Response(OK) }
    }

    private fun JsonElement.at(vararg path: String): JsonElement = path.fold(this) { node, key -> node.jsonObject.getValue(key) }
}
