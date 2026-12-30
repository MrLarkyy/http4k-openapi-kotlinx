package io.github.mrlarkyy.http4k.openapi.samples.quickstart

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.http4k.core.Method.GET
import org.http4k.core.Request
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickStartTest {
    @Test
    fun `the quick start document defines the schemas shown in the README`() {
        val expected = requireNotNull(javaClass.getResource("/quick-start-schemas.json")).readText()

        val schemas = document().getValue("components").jsonObject.getValue("schemas")

        assertEquals(Json.parseToJsonElement(expected), schemas)
    }

    @Test
    fun `the quick start operation has a text description`() {
        val paths = document().getValue("paths").jsonObject
        val operation = paths.getValue("/items").jsonObject.getValue("post")

        val description = operation.jsonObject.getValue("description")

        assertEquals(JsonPrimitive("Creates an item from the request body."), description)
    }

    @Test
    fun `the quick start document declares OpenAPI 3_1_0`() {
        val version = document().getValue("openapi")

        assertEquals(JsonPrimitive("3.1.0"), version)
    }

    private fun document(): JsonObject {
        val body = itemsApi()(Request(GET, "/openapi.json")).bodyString()
        return Json.parseToJsonElement(body).jsonObject
    }
}
