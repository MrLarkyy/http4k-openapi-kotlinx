package io.github.mrlarkyy.http4k.openapi.samples.overrides

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.http4k.core.Method.GET
import org.http4k.core.Request
import kotlin.test.Test
import kotlin.test.assertEquals

class OverridesTest {
    @Test
    fun `the overrides document defines the schemas shown in the README`() {
        val expected =
            requireNotNull(javaClass.getResource("/samples/overrides/overrides-schemas.json")).readText()

        val body = pricesApi()(Request(GET, "/openapi.json")).bodyString()
        val schemas =
            Json
                .parseToJsonElement(body)
                .jsonObject
                .getValue("components")
                .jsonObject
                .getValue("schemas")

        assertEquals(Json.parseToJsonElement(expected), schemas)
    }
}
