package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class Http4kDocumentExtTest {
    @Test
    fun `a webhook called like the example keyword is repaired while null descriptions in example data stay`() {
        val data = """{"description":null}"""
        val document =
            """{"webhooks":{"example":{"post":{"description":null,"requestBody":{"content":{"application/json":""" +
                """{"example":$data}}}}}}}"""

        val repaired = Json.parseToJsonElement(document).jsonObject.repaired()

        val expected =
            """{"webhooks":{"example":{"post":{"requestBody":{"content":{"application/json":{"example":$data}}}}}}}"""
        assertEquals(Json.parseToJsonElement(expected), repaired)
    }
}
