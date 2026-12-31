package io.github.mrlarkyy.http4k.openapi.samples.overrides

// snippet:start schema-overrides
import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaLimits
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization

/** An amount of money in one currency. */
data class Money(
    val cents: Long,
    val currency: String,
)

/** Writes [Money] as one string, such as `1250 EUR`. */
object MoneyAsText : KSerializer<Money> {
    override val descriptor = PrimitiveSerialDescriptor("shop.Money", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Money,
    ) = encoder.encodeString("${value.cents} ${value.currency}")

    override fun deserialize(decoder: Decoder): Money {
        val (cents, currency) = decoder.decodeString().split(' ')
        return Money(cents.toLong(), currency)
    }
}

/** Where a price applies. */
@Serializable
@SerialName("shop.Market")
data class Market(
    val region: String = "eu-1",
    val priority: Int = 1,
)

/** The body of the example route. */
@Serializable
@SerialName("shop.Price")
data class Price(
    @Contextual val total: Money,
    val attributes: JsonObject,
    val market: Market,
)

/** The format of the contract, which knows the serializer of [Money]. */
object ShopJson : ConfigurableKotlinxSerialization({
    serializersModule = SerializersModule { contextual(Money::class, MoneyAsText) }
})

/** A contract whose renderer is told the schemas that the descriptors do not give. */
fun pricesApi(): HttpHandler {
    val overrides =
        SchemaOverrides
            .Builder()
            .type(
                Money::class.java,
                buildJsonObject {
                    put("type", "string")
                    put("pattern", "^[0-9]+ [A-Z]{3}$")
                },
            ).serialName("kotlinx.serialization.json.JsonObject", buildJsonObject { put("type", "object") })
            .withoutDefault("shop.Market", "region")
            .build()
    val price = Price(Money(1250, "EUR"), buildJsonObject { put("color", "red") }, Market())
    val lens = ShopJson.run { Body.auto<Price>().toLens() }

    return contract {
        renderer =
            OpenApi3(
                ApiInfo("Prices API", "1.0.0"),
                ShopJson,
                apiRenderer = KotlinxApiRenderer(ShopJson, SchemaLimits(), overrides),
                version = OpenApiVersion._3_1_0,
            )
        descriptionPath = "/openapi.json"
        routes +=
            "/prices" meta {
                summary = "Set a price"
                description = "Sets the price from the request body."
                receiving(lens to price)
            } bindContract POST to { _: Request -> Response(OK) }
    }
}
// snippet:end schema-overrides
