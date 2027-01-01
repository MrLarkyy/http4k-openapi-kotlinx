package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class SchemaModelExtTest {
    @Test
    fun `renamed references are followed in webhooks as in paths`() {
        val document = Json.parseToJsonElement(document("#/components/schemas/Box-2")).jsonObject

        val renamed = document.withRenamedOperationRefs(mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"))

        assertEquals(Json.parseToJsonElement(document("#/components/schemas/Box_Int")), renamed)
    }

    @Test
    fun `a ref key inside the data of a schema is neither renamed nor collected`() {
        val data = """{"${'$'}ref":"#/components/schemas/Box-2"}"""
        val property = """{"default":$data,"enum":[$data],"example":$data}"""
        val source =
            """{"paths":{"/a":{"schema":{"properties":{"default":{"${'$'}ref":"#/components/schemas/Pong"},""" +
                """"value":$property}}}}}"""
        val document = Json.parseToJsonElement(source).jsonObject
        val names = ArrayList<String>()

        val renamed =
            document.withRenamedOperationRefs(
                mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"),
            )
        document.collectOperationSchemaNames(names)

        assertEquals(document, renamed)
        assertEquals(listOf("Pong"), names)
    }

    @Test
    fun `renamed references are followed in callbacks called like an example keyword`() {
        fun document(ref: String): String {
            val item =
                """{"{${'$'}request.body#/url}":{"post":{"requestBody":{"content":{"application/json":""" +
                    """{"schema":{"${'$'}ref":"#/components/schemas/$ref"}}}}}}}"""
            return """{"paths":{"/a":{"post":{"callbacks":{"example":$item,"examples":$item}}}}}"""
        }
        val source = Json.parseToJsonElement(document("Box-2")).jsonObject
        val names = ArrayList<String>()

        val renamed = source.withRenamedOperationRefs(mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"))
        source.collectOperationSchemaNames(names)

        assertEquals(Json.parseToJsonElement(document("Box_Int")), renamed)
        assertEquals(listOf("Box-2", "Box-2"), names)
    }

    @Test
    fun `a ref inside an extension value is neither renamed nor collected`() {
        val data = """{"schema":{"${'$'}ref":"#/components/schemas/Box-2"},"${'$'}ref":"#/components/schemas/Box-2"}"""
        val operation =
            """{"x-a":$data,"requestBody":{"content":{"application/json":{"schema":""" +
                """{"${'$'}ref":"#/components/schemas/Pong","x-a":$data}}}},""" +
                """"callbacks":{"done":{"x-a":$data,"{${'$'}url}":{"x-a":$data}}}}"""
        val source = """{"paths":{"x-a":$data,"/a":{"x-a":$data,"post":$operation}}}"""
        val document = Json.parseToJsonElement(source).jsonObject
        val names = ArrayList<String>()

        val renamed =
            document.withRenamedOperationRefs(mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"))
        document.collectOperationSchemaNames(names)

        assertEquals(document, renamed)
        assertEquals(listOf("Pong"), names)
    }

    @Test
    fun `a ref under a user name that starts like an extension is renamed and collected`() {
        fun document(ref: String): String {
            val target = """{"${'$'}ref":"#/components/schemas/$ref"}"""
            val schema =
                """{"properties":{"x-item":$target},"patternProperties":{"x-a":$target},""" +
                    """"${'$'}defs":{"x-a":$target}}"""
            val content = """{"application/json":{"schema":$schema}}"""
            val response = """{"headers":{"x-request-id":{"schema":$target}},"content":$content}"""
            val operation = """{"post":{"responses":{"200":$response}}}"""
            return """{"paths":{"/a":$operation},"webhooks":{"x-hook":$operation}}"""
        }
        val source = Json.parseToJsonElement(document("Box-2")).jsonObject
        val names = ArrayList<String>()

        val renamed = source.withRenamedOperationRefs(mapOf("#/components/schemas/Box-2" to "#/components/schemas/Box_Int"))
        source.collectOperationSchemaNames(names)

        assertEquals(Json.parseToJsonElement(document("Box_Int")), renamed)
        assertEquals(List(8) { "Box-2" }, names)
    }

    // A webhook may have any name, also one that means something else inside an operation.
    private fun document(ref: String): String {
        val operation = """{"post":{"requestBody":{"content":{"application/json":{"schema":{"${'$'}ref":"$ref"}}}}}}"""
        return """{"paths":{"/a":$operation},"webhooks":{"example":$operation}}"""
    }
}
