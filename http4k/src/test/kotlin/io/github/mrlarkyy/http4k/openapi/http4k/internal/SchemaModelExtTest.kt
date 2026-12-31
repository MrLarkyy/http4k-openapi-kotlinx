package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class SchemaModelExtTest {
    // The lowest supported http4k leaves webhook body schemas out of components, so no contract can produce this there.
    @Test
    fun `renamed references are followed in webhooks as in paths`() {
        val document = Json.parseToJsonElement(document("#/components/schemas/Box-2")).jsonObject

        val renamed = document.withRenamedOperationRefs(mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"))

        assertEquals(Json.parseToJsonElement(document("#/components/schemas/Box_Int")), renamed)
    }

    // A webhook may have any name, also one that means something else inside an operation.
    private fun document(ref: String): String {
        val operation = """{"post":{"requestBody":{"content":{"application/json":{"schema":{"${'$'}ref":"$ref"}}}}}}"""
        return """{"paths":{"/a":$operation},"webhooks":{"example":$operation}}"""
    }
}
