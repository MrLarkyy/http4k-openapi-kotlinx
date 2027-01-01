package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.ContractRoute
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization
import java.time.LocalDate

/** One contract whose bodies have required values of contextual serializers beside constant and derived defaults. */
object ContextualDefaultsContract {
    data class Money(
        val cents: Long,
        val currency: String,
    )

    object MoneySerializer : KSerializer<Money> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("shop.Money", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: Money,
        ) = encoder.encodeString("${value.cents} ${value.currency}")

        override fun deserialize(decoder: Decoder): Money {
            val (cents, currency) = decoder.decodeString().split(' ')
            require(currency.matches(CURRENCY)) { "not a currency" }
            return Money(cents.toLong(), currency)
        }

        private val CURRENCY = Regex("[A-Z]{3}")
    }

    object DateSerializer : KSerializer<LocalDate> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("shop.Date", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: LocalDate,
        ) = encoder.encodeString(value.toString())

        override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
    }

    @Serializable
    data class Offer(
        @Contextual val total: Money,
        @Contextual val until: LocalDate,
        val priority: Int = 1,
        val channel: String = "web",
        val currency: String = total.currency,
        val year: Int = until.year,
    )

    val format =
        ConfigurableKotlinxSerialization(
            json = {
                serializersModule =
                    SerializersModule {
                        contextual(Money::class, MoneySerializer)
                        contextual(LocalDate::class, DateSerializer)
                    }
            },
        )

    val overrides: SchemaOverrides =
        SchemaOverrides
            .Builder()
            .type(Money::class.java, schema("""{"type":"string","pattern":"^[0-9]+ [A-Z]{3}$"}"""))
            .type(LocalDate::class.java, schema("""{"type":"string","format":"date"}"""))
            .build()

    private val offers = format.run { Body.auto<Offer>().toLens() }

    fun routes(): List<ContractRoute> {
        val offer = Offer(Money(1250, "EUR"), LocalDate.of(2019, 3, 4))
        return listOf(
            "/offers" meta {
                description = "Defaults beside contextual values."
                receiving(offers to offer)
                returning(OK, offers to offer)
            } bindContract POST to { _: Request -> Response(OK) },
        )
    }

    private fun schema(text: String): JsonObject = Json.decodeFromString(JsonObject.serializer(), text)
}
