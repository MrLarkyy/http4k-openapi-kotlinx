package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.contract
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.contract.meta
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization
import java.time.Instant

/**
 * The contract whose generation speed is measured, by the JMH benchmarks and by the budget test alike: nested,
 * generic, sealed and recursive types, collections, defaults and one contextual value. Changing it moves the
 * recorded budgets.
 */
object ReferenceContract {
    private val example: Page<Order> =
        Page(
            listOf(
                Order(
                    id = "o-1",
                    customer = Customer("Ada", Address("Main 1", "Brno", "60200")),
                    lines = listOf(Line("sku-1", 2, Money(1250)), Line("sku-2", 1, Money(990, "CZK"))),
                    delivery = Courier(Address("Dock 4", "Praha")),
                    category = Category("books", listOf(Category("maps"))),
                    placedAt = Instant.parse("2026-03-04T05:06:07Z"),
                    tags = setOf("gift"),
                    attributes = mapOf("channel" to "web"),
                ),
            ),
        )

    private object Format : ConfigurableKotlinxSerialization({
        serializersModule = SerializersModule { contextual(Instant::class, InstantText) }
    })

    private val overrides =
        SchemaOverrides
            .Builder()
            .type(
                Instant::class.java,
                buildJsonObject {
                    put("type", "string")
                    put("format", "date-time")
                },
            ).build()

    /** A renderer that has generated nothing yet. */
    fun renderer(): KotlinxApiRenderer = KotlinxApiRenderer(Format, SchemaLimits(), overrides)

    /** The schema of the example response of the contract, as [renderer] builds it. */
    fun schema(renderer: KotlinxApiRenderer): JsonSchema<JsonElement> = renderer.toSchema(Listing(example), null, null)

    /** The contract served with its own new renderer. */
    fun service(): HttpHandler {
        val listing = Format.run { Body.auto<Listing>().toLens() }
        val order = Format.run { Body.auto<Order>().toLens() }
        return contract {
            renderer = OpenApi3(TestApiInfo.create("reference", "v1"), Format, apiRenderer = renderer())
            descriptionPath = "/openapi.json"
            routes +=
                "/orders" meta {
                    returning(OK, listing to Listing(example))
                } bindContract GET to { _: Request -> Response(OK) }
            routes +=
                "/orders" meta {
                    receiving(order to example.items.first())
                    returning(OK, order to example.items.first())
                } bindContract POST to { _: Request -> Response(OK) }
        }
    }

    /** The OpenAPI document of [service], generated anew by each call. */
    fun document(service: HttpHandler): String {
        val response = service(Request(GET, "/openapi.json"))
        check(response.status == OK) { "The reference document failed to generate: ${response.status}" }
        return response.bodyString()
    }

    object InstantText : KSerializer<Instant> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("reference.Instant", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: Instant,
        ) = encoder.encodeString(value.toString())

        override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
    }

    @Serializable
    data class Listing(
        val page: Page<Order>,
    )

    @Serializable
    data class Page<T>(
        val items: List<T>,
        val next: String? = null,
        val size: Int = 20,
    )

    @Serializable
    enum class Status { OPEN, PAID, SHIPPED }

    @Serializable
    data class Order(
        val id: String,
        val customer: Customer,
        val lines: List<Line>,
        val delivery: Delivery,
        val category: Category,
        @Contextual val placedAt: Instant,
        val status: Status = Status.OPEN,
        val tags: Set<String> = emptySet(),
        val attributes: Map<String, String> = emptyMap(),
        val note: String? = null,
    )

    @Serializable
    data class Customer(
        val name: String,
        val address: Address,
        val vip: Boolean = false,
    )

    @Serializable
    data class Address(
        val street: String,
        val city: String,
        val zip: String? = null,
    )

    @Serializable
    data class Line(
        val sku: String,
        val quantity: Int,
        val price: Money,
    )

    @Serializable
    data class Money(
        val amount: Long,
        val currency: String = "EUR",
    )

    @Serializable
    sealed interface Delivery

    @Serializable
    @SerialName("pickup")
    data class Pickup(
        val store: String,
    ) : Delivery

    @Serializable
    @SerialName("courier")
    data class Courier(
        val address: Address,
        val priority: Int = 1,
    ) : Delivery

    @Serializable
    data class Category(
        val name: String,
        val children: List<Category> = emptyList(),
    )
}
