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

    @Test
    fun `identical example branches of a query operation become one schema`() {
        fun document(schema: String) =
            """{"paths":{"/a":{"query":{"requestBody":{"content":{"application/json":{"schema":$schema}}}}}}}"""
        val branch = """{"type":"object"}"""

        val repaired = Json.parseToJsonElement(document("""{"oneOf":[$branch,$branch]}""")).jsonObject.repaired()

        assertEquals(Json.parseToJsonElement(document(branch)), repaired)
    }

    @Test
    fun `empty required lists are removed from schemas while those in example and default data stay`() {
        val data = """{"required":[]}"""

        fun document(empty: String) =
            """{"components":{"schemas":{"a":{$empty"type":"object","example":$data,"default":$data,""" +
                """"x-note":$data,"properties":{"required":{$empty"type":"object"}}}}},""" +
                """"paths":{"/a":{"post":{"requestBody":{"content":{"application/json":""" +
                """{"schema":{$empty"type":"object"},"example":$data}}}}}}}"""

        val repaired = Json.parseToJsonElement(document(""""required":[],""")).jsonObject.repaired()

        assertEquals(Json.parseToJsonElement(document("")), repaired)
    }
}
