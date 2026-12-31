package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import org.http4k.format.ConfigurableKotlinxSerialization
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

    @Serializable(with = MoneyAsText::class)
    data class Money(
        val amount: String,
    )

    object MoneyAsText : KSerializer<Money> {
        override val descriptor: SerialDescriptor =
            buildClassSerialDescriptor("probe.Money") { element<String>("amount") }

        override fun serialize(
            encoder: Encoder,
            value: Money,
        ) = encoder.encodeString(value.amount)

        override fun deserialize(decoder: Decoder): Money = Money(decoder.decodeString())
    }

    object InstantAsText : KSerializer<java.time.Instant> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Instant", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: java.time.Instant,
        ) = encoder.encodeString(value.toString())

        override fun deserialize(decoder: Decoder): java.time.Instant = java.time.Instant.parse(decoder.decodeString())
    }

    object InstantAsFraction : KSerializer<java.time.Instant> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Fraction", PrimitiveKind.DOUBLE)

        override fun serialize(
            encoder: Encoder,
            value: java.time.Instant,
        ) = encoder.encodeDouble(value.epochSecond + 1.5)

        override fun deserialize(decoder: Decoder): java.time.Instant = java.time.Instant.ofEpochSecond(decoder.decodeDouble().toLong())
    }

    @Serializable
    @SerialName("probe.Order")
    data class Order(
        val price: Money,
    )

    @Test
    fun `a property whose serializer writes another JSON type than its descriptor fails without the value`() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                KotlinxApiRenderer().toSchema(Order(Money("secret")), null, null)
            }

        assertEquals(
            "probe.Order.price: probe.Money: the schema says JSON object, but the example is written as JSON string; " +
                "describe it with SchemaOverrides.Builder().serialName(\"probe.Money\", ...)",
            failure.message,
        )
    }

    @Test
    fun `a body whose serializer writes another JSON type than its descriptor fails`() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                KotlinxApiRenderer().toSchema(Money("secret"), null, null)
            }

        assertEquals(
            "probe.Money: probe.Money: the schema says JSON object, but the example is written as JSON string; " +
                "describe it with SchemaOverrides.Builder().serialName(\"probe.Money\", ...)",
            failure.message,
        )
    }

    @Test
    fun `an override whose type contradicts the example fails`() {
        val format =
            ConfigurableKotlinxSerialization(
                json = { serializersModule = SerializersModule { contextual(java.time.Instant::class, InstantAsText) } },
            )
        val overrides =
            SchemaOverrides
                .Builder()
                .type(java.time.Instant::class.java, buildJsonObject { put("type", "integer") })
                .build()
        val renderer = KotlinxApiRenderer(format, SchemaLimits(), overrides)

        val failure =
            assertFailsWith<IllegalArgumentException> {
                renderer.toSchema(Timed(java.time.Instant.EPOCH), null, null)
            }

        assertEquals(
            "Timed.at: java.time.Instant: the override's `type` contradicts the example: " +
                "it says JSON number, but the example is written as JSON string",
            failure.message,
        )
    }

    @Test
    fun `an integer override for an example written with a fraction fails`() {
        val format =
            ConfigurableKotlinxSerialization(
                json = { serializersModule = SerializersModule { contextual(java.time.Instant::class, InstantAsFraction) } },
            )
        val overrides =
            SchemaOverrides
                .Builder()
                .type(java.time.Instant::class.java, buildJsonObject { put("type", "integer") })
                .build()
        val renderer = KotlinxApiRenderer(format, SchemaLimits(), overrides)

        val failure =
            assertFailsWith<IllegalArgumentException> {
                renderer.toSchema(Timed(java.time.Instant.EPOCH), null, null)
            }

        assertEquals(
            "Timed.at: java.time.Instant: the override's `type` contradicts the example: " +
                "it says JSON integer, but the example is written as JSON number with a fraction",
            failure.message,
        )
    }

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
        assertContains(JsonSchemaAccess.definitions(left).toString(), "\"token\":{\"type\":\"string\"}")
        assertContains(JsonSchemaAccess.definitions(right).toString(), "\"token\":{\"type\":\"integer\"}")
    }
}
