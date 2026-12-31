package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.lens.BiDiBodyLens

/** One contract with a schema override for each way a type can need one. */
object SchemaOverridesContract {
    /** Written as a text by [MoneySerializer], which only the serializers module knows. */
    data class Money(
        val cents: Long,
    )

    object MoneySerializer : KSerializer<Money> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("shop.Money", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: Money,
        ) = encoder.encodeString("${value.cents / 100}.00")

        override fun deserialize(decoder: Decoder): Money = Money(decoder.decodeString().substringBefore('.').toLong() * 100)
    }

    /** A class whose serializer writes a text. */
    @Serializable(StampSerializer::class)
    data class Stamp(
        val day: Int,
    )

    object StampSerializer : KSerializer<Stamp> {
        override val descriptor: SerialDescriptor = buildClassSerialDescriptor("shop.Stamp")

        override fun serialize(
            encoder: Encoder,
            value: Stamp,
        ) = encoder.encodeString("day-${value.day}")

        override fun deserialize(decoder: Decoder): Stamp = Stamp(decoder.decodeString().removePrefix("day-").toInt())
    }

    @Serializable
    @SerialName("shop.Code")
    @JvmInline
    value class Code(
        val value: Int,
    )

    @Serializable
    @SerialName("shop.Shape")
    sealed interface Shape

    @Serializable
    @SerialName("shop.Circle")
    data class Circle(
        val radius: Int,
    ) : Shape

    @Serializable
    data class Order(
        @Contextual val total: Money,
        @Contextual val refund: Money?,
        val placed: Stamp,
        val extra: JsonElement,
        val code: Code,
        val shape: Shape,
        val history: List<Stamp>,
        val byAmount: Map<
            @Contextual Money,
            Int,
        >,
    )

    val format =
        ConfigurableKotlinxSerialization(
            json = { serializersModule = SerializersModule { contextual(Money::class, MoneySerializer) } },
        )

    val overrides: SchemaOverrides =
        SchemaOverrides
            .Builder()
            .type(Money::class.java, schema("""{"type":"string","pattern":"^[0-9]+\\.[0-9]{2}$"}"""))
            .serialName("shop.Stamp", schema("""{"type":"string","description":"A day."}"""))
            .serialName("kotlinx.serialization.json.JsonElement", schema("{}"))
            .serialName("shop.Code", schema("""{"type":"integer","minimum":1}"""))
            .serialName(
                "shop.Shape",
                schema("""{"type":"object","properties":{"radius":{"type":"integer"}},"required":["radius"]}"""),
            ).build()

    private val order =
        Order(
            total = Money(1200),
            refund = null,
            placed = Stamp(1),
            extra = JsonPrimitive("note"),
            code = Code(7),
            shape = Circle(2),
            history = listOf(Stamp(2)),
            byAmount = mapOf(Money(100) to 4),
        )

    private val orders = format.run { Body.auto<Order>().toLens() }
    private val stamps = format.run { Body.auto<Stamp>().toLens() }
    private val amounts = format.run { Body.auto<Money>().toLens() }

    /** The path of each route with the body that its lens writes for the example of its request and response. */
    fun encoded(): Map<String, String> =
        mapOf(
            "/orders" to encode(orders, order),
            "/stamps" to encode(stamps, Stamp(5)),
            "/amounts" to encode(amounts, Money(300)),
        )

    fun routes(): List<ContractRoute> =
        listOf(
            route("/orders", "Overridden types as properties.", orders, order),
            route("/stamps", "An overridden class as the body.", stamps, Stamp(5)),
            route("/amounts", "A contextual class as the body.", amounts, Money(300)),
        )

    private fun schema(text: String): JsonObject = Json.decodeFromString(JsonObject.serializer(), text)

    private fun <T : Any> route(
        path: String,
        text: String,
        lens: BiDiBodyLens<T>,
        example: T,
    ): ContractRoute =
        path meta {
            description = text
            receiving(lens to example)
            returning(OK, lens to example)
        } bindContract POST to { _: Request -> Response(OK) }

    private fun <T : Any> encode(
        lens: BiDiBodyLens<T>,
        value: T,
    ): String = Response(OK).with(lens of value).bodyString()
}
