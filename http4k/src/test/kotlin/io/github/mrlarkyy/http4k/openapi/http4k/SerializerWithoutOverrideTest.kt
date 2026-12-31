package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class SerializerWithoutOverrideTest {
    object Left {
        class Token
    }

    object Right {
        class Token
    }

    @Serializable
    @SerialName("Timed")
    data class Timed(
        @Contextual val at: java.time.Instant,
    )

    @Serializable
    @SerialName("probe.Holder")
    data class LeftHolder(
        @Contextual val token: Left.Token,
    )

    @Serializable
    @SerialName("probe.Holder")
    data class RightHolder(
        @Contextual val token: Right.Token,
    )

    @Test
    fun `a contextual property without an override fails naming its class and the call that describes it`() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                KotlinxApiRenderer().toSchema(Timed(java.time.Instant.EPOCH), null, null)
            }

        assertEquals(
            "Timed.at: contextual serializer of java.time.Instant not supported yet; " +
                "describe it with SchemaOverrides.Builder().type(...)",
            failure.message,
        )
    }

    @Test
    fun `contextual classes of one simple name do not share the schema of their holders`() {
        val overrides =
            SchemaOverrides
                .Builder()
                .type(Left.Token::class.java, buildJsonObject { put("type", "string") })
                .type(Right.Token::class.java, buildJsonObject { put("type", "integer") })
                .build()
        val renderer = KotlinxApiRenderer(org.http4k.format.KotlinxSerialization, SchemaLimits(), overrides)
        val left = renderer.toSchema(LeftHolder(Left.Token()), null, null)
        val right = renderer.toSchema(RightHolder(Right.Token()), null, null)

        assertNotEquals(left.node, right.node)
        assertContains(left.definitions.toString(), "\"token\":{\"type\":\"string\"}")
        assertContains(right.definitions.toString(), "\"token\":{\"type\":\"integer\"}")
    }
}
