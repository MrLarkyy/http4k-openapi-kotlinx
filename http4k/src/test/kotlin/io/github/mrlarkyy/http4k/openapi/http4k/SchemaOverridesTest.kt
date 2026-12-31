package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.http4k.format.KotlinxSerialization
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SchemaOverridesTest {
    private val rejected =
        listOf(
            """{"type":"string","${'$'}ref":"s3cret"}""" to "/\$ref': keyword '\$ref' is not supported",
            """{"type":"string","nullable":true}""" to
                "/nullable': keyword 'nullable' is not allowed, nullability comes from the property",
            """{"type":"integer","exclusiveMinimum":7}""" to
                "/exclusiveMinimum': keyword 'exclusiveMinimum' is not supported",
            """{"type":"object","properties":{"a/b":{"type":"string","s3cret":1}}}""" to
                "/properties/a~1b/s3cret': keyword 's3cret' is not supported",
            """{"description":"s3cret"}""" to
                "/type': a schema other than {} needs one of the types string, number, integer, boolean, array, object",
            """{"type":"array"}""" to "/items': an array needs 'items'",
            """{"type":"string","maxLength":"s3cret"}""" to
                "/maxLength': keyword 'maxLength' must be a non-negative integer",
            """{"type":"string","enum":[]}""" to
                "/enum': keyword 'enum' must be a non-empty array of distinct values of type string",
            """{"type":"integer","default":"s3cret"}""" to "/default': keyword 'default' must be of type integer",
            """{"type":"string","title":"${"x".repeat(4096)}"}""" to "/title': longer than 4096 characters of JSON",
            """{"type":"string","example":${"[".repeat(16)}${"]".repeat(16)}}""" to
                "/example${"/0".repeat(15)}': nested deeper than 16 levels",
        )

    @Test
    fun `a malformed override is rejected by its key, keyword and pointer without its values`() {
        val messages =
            rejected.map { (schema, _) ->
                assertFailsWith<IllegalArgumentException> {
                    SchemaOverrides.Builder().serialName("probe.Money", json(schema))
                }.message
            }

        assertEquals(
            rejected.map { (_, reason) -> "Schema override for serial name 'probe.Money' is invalid at '$reason" },
            messages,
        )
    }

    @Test
    fun `a primitive class repeats the override of its boxed class`() {
        val builder = SchemaOverrides.Builder().type(Int::class.javaObjectType, json("{}"))

        val failure =
            assertFailsWith<IllegalArgumentException> { builder.type(Int::class.javaPrimitiveType!!, json("{}")) }

        assertEquals("There is already a schema override for type java.lang.Integer", failure.message)
    }

    @Test
    fun `built overrides ignore later changes to the source schema and the builder`() {
        val source = linkedMapOf("type" to JsonPrimitive("string"))
        val builder = SchemaOverrides.Builder().serialName("probe.Money", JsonObject(source))
        val overrides = builder.build()

        source["type"] = JsonPrimitive("integer")
        builder.serialName("probe.Other", json("{}"))

        assertEquals(mapOf("probe.Money" to json("""{"type":"string"}""")), overrides.serialNames)
    }

    @Test
    fun `an override of a subclass inside a choice fails asking for the base type`() {
        val overrides = SchemaOverrides.Builder().serialName("probe.Coin", json("""{"type":"object"}""")).build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(Purse(Coin(1)), null, null) }

        assertContains(failure.message.orEmpty(), "override the base type instead")
    }

    @Serializable
    sealed interface Money

    @Serializable
    @SerialName("probe.Coin")
    data class Coin(
        val value: Int,
    ) : Money

    @Serializable
    data class Purse(
        val money: Money,
    )

    private fun json(text: String): JsonObject = Json.decodeFromString(JsonObject.serializer(), text)
}
