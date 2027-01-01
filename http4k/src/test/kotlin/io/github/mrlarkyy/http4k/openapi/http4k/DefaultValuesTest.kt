package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import io.github.mrlarkyy.http4k.openapi.http4k.internal.definitionOrder
import kotlinx.serialization.Contextual
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DefaultValuesTest {
    private companion object {
        const val FIXED = """{"fixed":7}"""

        val constructed = AtomicInteger()
        val counted = AtomicInteger()

        fun Plant?.shape(): String = if ((this as? Bough)?.left == null) "flat" else "deep"
    }

    @Serializable
    enum class Size { SMALL, LARGE }

    @Serializable
    data class Settings(
        val name: String,
        val limit: Int = 10,
        val label: String? = null,
        val size: Size = Size.LARGE,
        val nested: Nested = Nested(),
    )

    @Serializable
    data class Nested(
        val depth: Int = 3,
    )

    @Serializable
    data class Holder(
        val child: Child?,
    )

    @Serializable
    data class Child(
        val id: String,
        val mode: String = "auto",
    )

    @Serializable
    data class Business(
        val isCompany: Boolean,
        val vatId: String? = null,
        val taxRate: Int = if (isCompany) 0 else 21,
    ) {
        init {
            require(!isCompany || vatId != null)
        }
    }

    @Serializable
    enum class Legal { PERSON, COMPANY }

    @Serializable
    data class Client(
        val legal: Legal,
        val vatId: String? = null,
        val taxRate: Int = if (legal == Legal.COMPANY) 0 else 21,
    ) {
        init {
            require(legal != Legal.COMPANY || vatId != null)
        }
    }

    @Serializable
    data class Owned(
        val owner: String?,
        val hasOwner: Boolean = owner != null,
    ) {
        init {
            require(owner != null)
        }
    }

    @Serializable
    data class Switched(
        val active: Boolean,
        val size: Size,
        val fixed: Int = 7,
    )

    @Serializable
    data class Bulk(
        val id: Int,
        val items: List<String>,
        val fixed: Int = 7,
    )

    @Serializable
    data class Varying(
        val name: String,
        val size: Size,
        val random: Long = Random.nextLong(),
        val clock: Long = System.currentTimeMillis(),
        val slug: String = name,
        val shout: String = size.name,
        val fixed: Int = 7,
    )

    @Serializable
    data class Checked(
        val code: String,
        val copy: String = code,
        val fixed: Int = 7,
    ) {
        init {
            require(code == "ok") { "bad code" }
        }
    }

    @Serializable
    data class Page(
        val size: Int = 20,
        val limit: Int = size,
        val sort: String = "id",
    )

    @Serializable
    data class Dated(
        val id: String,
        val year: Int = LocalDate.now().year,
    )

    object Region {
        var current = "eu"
    }

    @Serializable
    data class Deployed(
        val name: String,
        val region: String = Region.current,
    )

    @Serializable
    @SerialName("Deployment")
    data class Deployment(
        val region: String = "eu-internal",
        val zone: Int = 1,
    )

    @Serializable
    sealed interface Target {
        @Serializable
        data class Cloud(
            val on: Deployment = Deployment(),
        ) : Target
    }

    @Serializable
    @SerialName("Stack")
    data class Stack(
        val main: Deployment = Deployment(),
        val all: List<Deployment> = listOf(Deployment()),
        val named: Map<String, Deployment> = mapOf("a" to Deployment()),
        val choice: Target = Target.Cloud(),
        val none: List<Deployment> = emptyList(),
        val fixed: Int = 7,
    )

    @Serializable
    data class Subscription(
        val plan: String,
        val seats: Int = 1,
    ) {
        init {
            require(plan == "basic" || plan == "premium")
        }
    }

    @Serializable
    data class Taxed(
        val country: String,
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    data class Unfinished(
        val code: String,
        val fixed: Int = 7,
    ) {
        init {
            if (code != "ok") TODO()
        }
    }

    @Serializable
    data class Rejecting(
        val name: String = "",
    ) {
        init {
            constructed.incrementAndGet()
            require(name.isNotEmpty()) { "name is empty" }
        }
    }

    @Serializable
    data class Chain(
        val next: List<Chain>,
        val mark: Int = 1,
    )

    @Serializable
    data class Strict(
        val name: String = "",
    ) {
        init {
            require(name.isNotEmpty()) { "name is empty" }
        }
    }

    @Serializable
    data class Huge(
        val text: String = "x".repeat(5000),
        val short: String = "s",
    )

    @Serializable
    data class Owner(
        val name: String,
    )

    @Serializable
    data class Tagged(
        val owner: Owner,
        val nick: String?,
        val label: String = owner.name,
        val shown: String = nick ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    data class Cart(
        val items: List<String>,
        val prices: Map<Int, String>,
        val count: Int = items.size,
        val head: String = items.firstOrNull() ?: "none",
        val priced: Int = prices.size,
        val fixed: Int = 7,
    )

    @Serializable
    data class Catalog(
        val children: List<Child?>,
        val nested: Map<String, Nested>,
    )

    // The hash follows the mode, so another default moves the item within a hash set.
    @Serializable
    data class Hashed(
        val id: String,
        val mode: String = "auto",
    ) {
        override fun hashCode(): Int = mode.length
    }

    @Serializable
    data class Bag(
        val items: HashSet<Hashed>,
    )

    @Serializable
    @SerialName("Twin")
    data class FirstTwin(
        val same: Int = 1,
        val differs: Int = 2,
    )

    @Serializable
    @SerialName("Twin")
    data class SecondTwin(
        val same: Int = 1,
        val differs: Int = 3,
    )

    @Serializable
    sealed interface Shape

    @Serializable
    @SerialName("circle")
    data class Circle(
        val radius: Int,
        val unit: String = "cm",
    ) : Shape

    @Serializable
    @SerialName("dot")
    data object Dot : Shape

    @Serializable
    data class Outline(
        val shape: Shape,
        val frame: Shape?,
        val round: Boolean = shape is Circle,
        val framed: Boolean = frame != null,
    )

    @Serializable
    data class Canvas(
        val shape: Shape,
        val caption: String = shape.toString(),
    )

    // An item with another id moves behind the second one within a hash set.
    @Serializable
    data class Ranked(
        val id: String,
        val mode: String = "auto",
    ) {
        override fun hashCode(): Int = listOf("first", "second", id).indexOf(id)
    }

    @Serializable
    data class Ranking(
        val items: HashSet<Ranked>,
    )

    abstract class TextSerializer<T : Any>(
        name: String,
        private val read: (String) -> T,
    ) : KSerializer<T> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("test.$name", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: T,
        ) = encoder.encodeString(value.toString())

        override fun deserialize(decoder: Decoder): T = read(decoder.decodeString())
    }

    object DateSerializer : TextSerializer<LocalDate>("Date", LocalDate::parse)

    object DateTimeSerializer : TextSerializer<LocalDateTime>("DateTime", LocalDateTime::parse)

    object InstantSerializer : TextSerializer<Instant>("Instant", Instant::parse)

    object UuidSerializer : TextSerializer<UUID>("Uuid", UUID::fromString)

    object ClampingSerializer : KSerializer<Int> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("test.Clamping", PrimitiveKind.INT)

        override fun serialize(
            encoder: Encoder,
            value: Int,
        ) = encoder.encodeInt(value)

        override fun deserialize(decoder: Decoder): Int = decoder.decodeInt().coerceAtMost(100)
    }

    @Serializable
    data class Plugin(
        val type: String? = null,
    ) {
        init {
            type?.let { Class.forName(it) }
        }
    }

    @Serializable
    data class Digest(
        val algorithm: String,
        val rounds: Int = 1,
    ) {
        init {
            MessageDigest.getInstance(algorithm)
        }
    }

    @Serializable
    data class Computed(
        val email: String,
        val date: String,
        val from: Int,
        val to: Int,
        val total: Int,
        val count: Int,
        val tags: List<String>,
        val text: String?,
        val prices: List<Int>,
        val labels: Map<String, Int>,
        val yes: Boolean,
        val no: Boolean,
        val never: Boolean,
        val size: Int = 20,
        val user: String = email.substringBefore('@'),
        val year: String = date.take(4),
        val length: Int = to - from,
        val pages: Int = total / 10,
        val available: Boolean = count > 0,
        val tagged: Boolean = tags.isNotEmpty(),
        val hasText: Boolean = text != null,
        val cheapest: Int = prices.min(),
        val mainKey: String = labels.keys.first(),
        val differing: Boolean = yes && no,
        val equal: Boolean = no && never,
        val half: Int = size / 10,
        val fixed: Int = 7,
    )

    @Serializable
    data class Flags(
        val left: Boolean = false,
        val right: Boolean = false,
        val both: Boolean = left && right,
        val fixed: Int = 7,
    )

    @Serializable
    data class Initialed(
        val name: String,
        val initial: String = name.take(1),
        val fixed: Int = 7,
    ) {
        init {
            require(name.isNotEmpty()) { "name is empty" }
        }
    }

    @Serializable
    data class Customer(
        val name: String,
        val currency: String,
    ) {
        init {
            require(currency in setOf("CZK", "EUR")) { "unknown currency" }
        }
    }

    @Serializable
    data class Order(
        val customer: Customer,
        val currency: String = customer.currency,
    )

    @Serializable
    data class Priced(
        val currency: String = "CZK",
        val shown: String = currency,
    ) {
        init {
            require(currency in setOf("CZK", "EUR")) { "unknown currency" }
        }
    }

    @Serializable
    data class Vat(
        val country: String,
        val rate: Int = if (country == "CZ") 21 else 0,
    ) {
        init {
            require(country in setOf("CZ", "SK")) { "unknown country" }
        }
    }

    @Serializable
    data class Due(
        @Serializable(with = DateSerializer::class)
        val dueDate: LocalDate? = null,
        val overdue: Boolean = dueDate != null,
    )

    @Serializable
    data class Active(
        @Serializable(with = InstantSerializer::class)
        val deletedAt: Instant?,
        val isActive: Boolean = deletedAt == null,
        val fixed: Int = 7,
    )

    @Serializable
    data class Booking(
        @Serializable(with = DateSerializer::class)
        val date: LocalDate,
        val seats: Int = 1,
    )

    @Serializable
    data class Links(
        @Serializable(with = UuidSerializer::class)
        val parent: UUID?,
        @Serializable(with = DateTimeSerializer::class)
        val at: LocalDateTime?,
        val seats: Int = 1,
    )

    @Serializable
    data class Orders(
        val items: List<Taxed>,
    )

    @Serializable
    data class TaxedByKey(
        val items: Map<String, Taxed>,
    )

    @Serializable
    data class Level1(
        val next: Level2,
    )

    @Serializable
    data class Level2(
        val next: Level3,
    )

    @Serializable
    data class Level3(
        val next: Level4,
    )

    @Serializable
    data class Level4(
        val next: Owner,
    )

    @Serializable
    data class Adopted(
        val owner: Level1?,
        val hasOwner: Boolean = owner != null,
    )

    @Serializable
    data class Labelled(
        val owner: Owner,
        val label: String = owner.name,
    )

    @Serializable
    data class Clamped(
        @Serializable(with = ClampingSerializer::class)
        val size: Int,
        val limit: Int = size,
        val fixed: Int = 7,
    )

    // Reads every unknown currency as CZK.
    object CurrencySerializer : TextSerializer<String>("Currency", { if (it == "EUR") it else "CZK" })

    @Serializable
    data class Corrected(
        @Serializable(with = CurrencySerializer::class)
        val currency: String,
        val shown: String = currency,
    )

    @Serializable
    enum class Plan { FREE, BASIC, PRO }

    @Serializable
    data class Planned(
        val plan: Plan,
        val limit: Int = if (plan == Plan.PRO) 100 else 10,
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Tier

    @Serializable
    @SerialName("a-basic")
    data class Basic(
        val id: String,
    ) : Tier

    @Serializable
    @SerialName("b-plus")
    data class Plus(
        val id: String,
    ) : Tier

    @Serializable
    @SerialName("c-pro")
    data class Pro(
        val id: String,
    ) : Tier

    @Serializable
    data class Subscribed(
        val tier: Tier,
        val limit: Int = if (tier is Pro) 100 else 10,
        val fixed: Int = 7,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class Hidden(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val size: Int = 20,
        val limit: Int = size,
        val fixed: Int = 7,
    )

    @Serializable
    data class Unbounded(
        val max: Double = Double.POSITIVE_INFINITY,
        val min: Double = 0.5,
    )

    @Serializable
    data class Counted(
        val id: Int,
        val mark: Int = 1,
    ) {
        init {
            counted.incrementAndGet()
        }
    }

    @Serializable
    data class Counters(
        val items: List<Counted>,
    )

    @Serializable
    @SerialName("Rollout")
    data class Rollout(
        @Contextual val on: Deployment = Deployment(),
        val label: String = on.region,
    )

    @Serializable
    @SerialName("Schedule")
    data class Schedule(
        val days: Map<
            @Contextual LocalDate,
            Int,
        > = mapOf(LocalDate.of(2020, 1, 1) to 1, LocalDate.of(2020, 1, 2) to 2),
        val year: Int = days.keys.first().year,
    )

    @Serializable
    sealed interface Reply<out T>

    @Serializable
    @SerialName("Found")
    data class Found<T>(
        val value: T,
    ) : Reply<T>

    @Serializable
    data class Reading<T>(
        val reply: Reply<T>,
    )

    @Serializable
    @SerialName("Report")
    data class Report(
        val reading: Reading<Deployment> = Reading(Found(Deployment())),
        val label: String = (reading.reply as Found).value.region,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Stash")
    data class Stash(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val on: Deployment = Deployment(),
        val label: String = on.region,
    )

    @Serializable
    sealed interface Payment

    @Serializable
    @SerialName("Coin")
    data class Coin(
        val code: String,
    ) : Payment {
        init {
            require(code in setOf("EUR", "USD", "CZK"))
        }
    }

    @Serializable
    @SerialName("Cash")
    data object Cash : Payment

    @Serializable
    @SerialName("CoinList")
    data class CoinList(
        val coins: List<Coin> = listOf(Coin("EUR")),
        val main: String = coins.firstOrNull()?.code ?: "EUR",
    )

    @Serializable
    @SerialName("CoinSet")
    data class CoinSet(
        val coins: Set<Coin> = setOf(Coin("EUR")),
        val main: String = coins.first().code,
    )

    @Serializable
    @SerialName("CoinMap")
    data class CoinMap(
        val coins: Map<String, Coin> = mapOf("a" to Coin("EUR")),
        val main: String = coins.values.first().code,
    )

    @Serializable
    @SerialName("Rates")
    data class Rates(
        val rates: Map<String, Int> = mapOf("EUR" to 1),
        val main: String = rates.keys.first(),
    ) {
        init {
            require(rates.keys.all { it in setOf("EUR", "USD", "CZK") })
        }
    }

    @Serializable
    @SerialName("MaybeCoin")
    data class MaybeCoin(
        val coin: Coin? = Coin("EUR"),
        val main: String = coin?.code ?: "EUR",
    )

    @Serializable
    @SerialName("Paid")
    data class Paid(
        val payment: Payment = Coin("EUR"),
        val main: String = (payment as? Coin)?.code ?: "EUR",
    )

    @Serializable
    @SerialName("Channels")
    data class Channels(
        val enabled: List<Boolean>,
        val sms: Boolean = enabled[1],
        val fixed: Int = 7,
    ) {
        init {
            require(!enabled.all { it })
        }
    }

    @Serializable
    @SerialName("Grid")
    data class Grid(
        val rows: List<List<Int>>,
        val second: Int = rows[1].size,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Groups")
    data class Groups(
        val groups: Map<String, Map<String, Int>>,
        val second: Int = groups.values.elementAt(1).size,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Baskets")
    data class Baskets(
        val amounts: List<List<Int>>,
        val fixed: Int = 7,
    ) {
        init {
            require(amounts.all { row -> row.isNotEmpty() && row.all { it > 0 } })
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Quiet")
    data class Quiet(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val debug: Boolean = false,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val region: String = "eu-internal",
        val fixed: Int = 7,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Silent")
    data class Silent(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val region: String = "eu-internal",
    )

    @Serializable
    @SerialName("SilentReport")
    data class SilentReport(
        val reading: Reading<Silent> = Reading(Found(Silent())),
        val label: String = (reading.reply as Found).value.region,
    )

    @Serializable
    @SerialName("Dep")
    data class Dep(
        val zone: Int,
        val region: String = "eu-internal",
    )

    @Serializable
    data class Wrapper(
        val id: Int,
        val dep: Dep = Dep(5),
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Stowed")
    data class Stowed(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val on: Wrapper = Wrapper(7),
        val label: String = on.dep.region,
    )

    @Serializable
    @SerialName("Limits")
    data class Limits(
        val custom: Int? = null,
        val limit: Int = custom ?: 1,
    )

    @Serializable
    data class Holding(
        val plan: String = "basic",
    )

    @Serializable
    @SerialName("Hosted")
    data class Hosted(
        val owner: Holding?,
        val tier: String = owner?.plan ?: "basic",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Quoted")
    data class Quoted(
        val prices: List<Int>,
        val first: Int = prices.firstOrNull() ?: 1,
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Fee

    @Serializable
    @SerialName("Free")
    data object Free : Fee

    @Serializable
    @SerialName("Flat")
    data class Flat(
        val amount: Int,
    ) : Fee

    @Serializable
    @SerialName("Charged")
    data class Charged(
        val fee: Fee,
        val amount: Int = (fee as? Flat)?.amount ?: 1,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Table")
    data class Table(
        val rows: List<List<Int>>,
        val second: Int = rows[1].firstOrNull() ?: 1,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("NoCoin")
    data class NoCoin(
        val coin: Coin? = null,
        val main: String = coin?.code ?: "EUR",
    )

    @Serializable
    @SerialName("Sparse")
    data class Sparse(
        val id: Int,
        val first: String? = null,
        val second: Int? = null,
        val third: Boolean? = null,
        val fourth: Nested? = null,
        val fifth: List<String>? = null,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Firm")
    data class Firm(
        val country: String,
        val vat: String? = null,
        val rate: Int = if (country == "CZ") 21 else 0,
    ) {
        init {
            require(country != "CZ" || vat != null)
        }
    }

    object WriteOnlySerializer : TextSerializer<LocalDate>("WriteOnly", { throw IllegalArgumentException("write only") })

    @Serializable
    data class Export(
        @Serializable(with = WriteOnlySerializer::class)
        val at: LocalDate,
        val child: Child,
    )

    @Serializable
    @SerialName("Site")
    data class Site(
        val id: String,
        val region: String = "eu-internal",
        val code: String = "eu",
        val port: Int = 7,
    )

    @Serializable
    @SerialName("Shipment")
    data class Shipment(
        val site: Site,
        val target: String = "eu-internal",
        val origin: String = Site("a").region,
        val urls: List<String> = listOf("https://eu-internal.example.com"),
        val backup: String = "us-east",
        val kind: String = "neutral",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Charge

    @Serializable
    @SerialName("Gratis")
    data object Gratis : Charge

    @Serializable
    @SerialName("Levy")
    data class Levy(
        val id: Int,
        val currency: String = "EUR",
    ) : Charge

    @Serializable
    @SerialName("Bill")
    data class Bill(
        val charges: List<Charge>,
        val currency: String = (charges.firstOrNull() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Tariff")
    data class Tariff(
        val charges: Map<String, Charge>,
        val currency: String = (charges.values.firstOrNull() as? Levy)?.currency ?: "EUR",
        val name: String = charges.keys.firstOrNull() ?: "x",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Tariffs")
    data class Tariffs(
        val rows: List<Map<String, Charge>>,
        val currency: String = (rows.firstOrNull()?.values?.firstOrNull() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    ) {
        init {
            require(rows.all { row -> row.keys.all { it.length >= 3 } })
        }
    }

    @Serializable
    data class Bearer(
        val charge: Charge,
    )

    @Serializable
    data class FreeBearer(
        val charge: Charge = Gratis,
    )

    @Serializable
    @SerialName("Invoice")
    data class Invoice(
        val bearer: Bearer?,
        val currency: String = (bearer?.charge as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("FreeInvoice")
    data class FreeInvoice(
        val bearers: List<FreeBearer>,
        val currency: String = (bearers.firstOrNull()?.charge as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class Payer(
        val charge: Charge? = Gratis,
    )

    @Serializable
    data class NoPayer(
        val charge: Charge? = null,
    )

    @Serializable
    data class PayerList(
        val charges: List<Charge> = listOf(Gratis),
    )

    @Serializable
    data class PayerMap(
        val charges: Map<String, Charge> = mapOf("a" to Gratis),
    )

    @Serializable
    data class PayerRows(
        val rows: Map<String, List<Charge?>> = mapOf("a" to listOf(Gratis)),
    ) {
        fun first(): Charge? = rows.values.firstOrNull()?.firstOrNull()
    }

    @Serializable
    data class PayerGrid(
        val grid: Map<String, Map<String, List<Charge>>> = emptyMap(),
    ) {
        fun first(): Charge? = grid.values.firstNotNullOfOrNull { it.values.firstOrNull()?.firstOrNull() }
    }

    @Serializable
    data class Payers(
        val payers: List<Payer?> = listOf(Payer()),
    )

    @Serializable
    @SerialName("PaidByOne")
    data class PaidByOne(
        val payer: Payer?,
        val currency: String = (payer?.charge as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByNone")
    data class PaidByNone(
        val payer: NoPayer?,
        val currency: String = (payer?.charge as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByList")
    data class PaidByList(
        val payer: PayerList?,
        val currency: String = (payer?.charges?.firstOrNull() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByMap")
    data class PaidByMap(
        val payer: PayerMap?,
        val currency: String = (payer?.charges?.values?.firstOrNull() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByRows")
    data class PaidByRows(
        val payer: PayerRows?,
        val currency: String = (payer?.first() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByGrid")
    data class PaidByGrid(
        val payer: PayerGrid?,
        val currency: String = (payer?.first() as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("PaidByMany")
    data class PaidByMany(
        val payers: Payers?,
        val currency: String = (payers?.payers?.firstOrNull()?.charge as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Tree

    @Serializable
    @SerialName("Twig")
    data class Twig(
        val name: String = "twig",
    ) : Tree

    @Serializable
    @SerialName("Fork")
    data class Fork(
        val left: Tree? = null,
        val right: Tree? = null,
        val label: String = "fork",
    ) : Tree

    @Serializable
    @SerialName("Garden")
    data class Garden(
        val tree: Tree?,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Lineage")
    data class Lineage(
        val parent: Lineage? = null,
        val name: String = "none",
        val grandparent: String = parent?.parent?.name ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Filter

    @Serializable
    @SerialName("AllOf")
    data class AllOf(
        val filters: List<Filter> = emptyList(),
    ) : Filter

    @Serializable
    @SerialName("AnyOf")
    data class AnyOf(
        val filters: Map<String, Filter> = emptyMap(),
    ) : Filter

    @Serializable
    @SerialName("NoneOf")
    data class NoneOf(
        val filters: Set<Filter> = emptySet(),
    ) : Filter

    @Serializable
    @SerialName("Unless")
    data class Unless(
        val filter: Filter? = null,
        val otherwise: Filter? = null,
    ) : Filter

    @Serializable
    @SerialName("Wrapped")
    data class Wrapped(
        val filter: Filter = Named(),
    ) : Filter

    @Serializable
    @SerialName("Named")
    data class Named(
        val name: String = "any",
    ) : Filter

    @Serializable
    @SerialName("Query")
    data class Query(
        val filter: Filter?,
        val limit: Int = 7,
    )

    @Serializable
    sealed interface Seat

    @Serializable
    @SerialName("Standing")
    data object Standing : Seat

    @Serializable
    @SerialName("Unseated")
    data object Unseated : Seat

    @Serializable
    @SerialName("Numbered")
    data class Numbered(
        val row: String,
    ) : Seat {
        init {
            require(row.length == 3)
        }
    }

    @Serializable
    @SerialName("Ticket")
    data class Ticket(
        val seat: Seat?,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("Shell9")
    data class Shell9(
        val name: String = "x",
    )

    @Serializable
    @SerialName("Shell8")
    data class Shell8(
        val next: Shell9? = null,
    )

    @Serializable
    @SerialName("Shell7")
    data class Shell7(
        val next: Shell8? = null,
    )

    @Serializable
    @SerialName("Shell6")
    data class Shell6(
        val next: Shell7? = null,
    )

    @Serializable
    @SerialName("Shell5")
    data class Shell5(
        val next: Shell6? = null,
    )

    @Serializable
    @SerialName("Shell4")
    data class Shell4(
        val next: Shell5? = null,
    )

    @Serializable
    @SerialName("Shell3")
    data class Shell3(
        val next: Shell4? = null,
    )

    @Serializable
    @SerialName("Shell2")
    data class Shell2(
        val next: Shell3? = null,
    )

    @Serializable
    @SerialName("Shell1")
    data class Shell1(
        val next: Shell2? = null,
    )

    @Serializable
    @SerialName("EightShells")
    data class EightShells(
        val first: Shell2?,
        val fixed: Int = 7,
    )

    @Serializable
    @SerialName("NineShells")
    data class NineShells(
        val first: Shell1?,
        val fixed: Int = 7,
    )

    @Serializable
    data class FourTiers(
        val a: Tier,
        val b: Tier,
        val c: Tier,
        val d: Tier,
    )

    @Serializable
    data class SixteenTiers(
        val a: FourTiers,
        val b: FourTiers,
        val c: FourTiers,
        val d: FourTiers,
    )

    @Serializable
    data class ManyTiers(
        val a: SixteenTiers,
        val b: SixteenTiers,
        val c: SixteenTiers,
        val d: SixteenTiers,
        val e: SixteenTiers,
        val f: SixteenTiers,
        val g: SixteenTiers,
        val h: SixteenTiers,
    )

    @Serializable
    @SerialName("Bundle")
    data class Bundle(
        val tiers: List<ManyTiers>,
        val label: String = tiers.joinToString { (it.h.d.d as? Pro)?.id ?: "" },
    )

    @Serializable
    @SerialName("Readings")
    data class Readings(
        val rows: List<List<Int?>>,
        val second: Int = rows[1].firstOrNull() ?: 1,
        val fixed: Int = 7,
    )

    @Serializable
    data class Address(
        val city: String,
    )

    @Serializable
    @SerialName("Shop")
    data class Shop(
        val address: Address = Address("Prague"),
        val billing: Address = Address("Brno"),
        val sort: String = "city",
        val shown: String = "Prague",
    )

    @Serializable
    @SerialName("Labels")
    data class Labels(
        val texts: Map<String, String> = mapOf("tier" to "gold"),
        val key: String = "tier",
        val value: String = "gold",
        val sort: String = "name",
    )

    @Serializable
    @SerialName("Till")
    data class Till(
        val charge: Charge = Levy(1, "EUR"),
        val kind: String = "Levy",
        val sort: String = "currency",
        val currency: String = "EUR",
    )

    @Serializable
    data class Party(
        val id: String,
        val name: String,
        val email: String,
        val phone: String,
        val address: Address,
        val charge: Charge,
        val tier: Tier,
        val note: String? = null,
        val language: String = "en",
    )

    @Serializable
    @SerialName("Listing")
    data class Listing(
        val id: Int,
        val title: String,
        val seller: Party? = null,
        val buyer: Party? = null,
        val agent: Party? = null,
        val owner: Party? = null,
        val notary: Party? = null,
        val witness: Party? = null,
        val fixed: Int = 7,
    )

    @Serializable
    data class Listings(
        val items: List<Listing>,
    )

    // The subclass that does not contain itself is the first by serial name here and in the next hierarchies.
    @Serializable
    sealed interface Plant

    @Serializable
    @SerialName("Acorn")
    data class Acorn(
        val weight: Int = 1,
    ) : Plant

    @Serializable
    @SerialName("Bough")
    data class Bough(
        val left: Plant? = null,
        val label: String = "bough",
    ) : Plant

    @Serializable
    data class PlantOrNull(
        val plant: Plant?,
        val shape: String = plant.shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class PlantList(
        val plants: List<Plant>,
        val shape: String = plants.firstOrNull().shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class PlantListOrNull(
        val plants: List<Plant>?,
        val shape: String = plants?.firstOrNull().shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class PlantMap(
        val plants: Map<String, Plant>,
        val shape: String = plants.values.firstOrNull().shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class PlantMapOfLists(
        val plants: Map<String, List<Plant>>,
        val shape: String =
            plants.values
                .firstOrNull()
                ?.firstOrNull()
                .shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class OptionalPlantList(
        val name: String,
        val plants: List<Plant> = emptyList(),
        val shape: String = plants.firstOrNull().shape(),
        val fixed: Int = 7,
    )

    @JvmInline
    @Serializable
    value class Plants(
        val all: List<Plant>,
    )

    @Serializable
    data class WrappedPlantList(
        val plants: Plants,
        val shape: String = plants.all.firstOrNull().shape(),
        val fixed: Int = 7,
    )

    @Serializable
    data class Trunk(
        val left: Wood? = null,
    )

    @Serializable
    sealed interface Wood

    @Serializable
    @SerialName("Bark")
    data class Bark(
        val weight: Int = 1,
    ) : Wood

    @Serializable
    @SerialName("Branch")
    data class Branch(
        val trunk: Trunk? = null,
        val label: String = "branch",
    ) : Wood

    @Serializable
    data class WoodList(
        val woods: List<Wood>,
        val shape: String = if ((woods.firstOrNull() as? Branch)?.trunk?.left == null) "flat" else "deep",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Payee

    @Serializable
    @SerialName("Bank")
    data class Bank(
        val iban: String = "x",
    ) : Payee

    @Serializable
    @SerialName("Person")
    data class Person(
        val parent: Person? = null,
        val name: String = "none",
    ) : Payee

    @Serializable
    data class PayeeList(
        val payees: List<Payee>,
        val label: String = (payees.firstOrNull() as? Person)?.parent?.parent?.name ?: "none",
        val fixed: Int = 7,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @JsonClassDiscriminator("kind")
    sealed interface Figure

    @Serializable
    @SerialName("Blot")
    data object Blot : Figure

    @Serializable
    @SerialName("Ring")
    data class Ring(
        val unit: String = "cm",
        val inner: Figure? = null,
    ) : Figure

    @Serializable
    data class FigureList(
        val figures: List<Figure>,
        val unit: String = ((figures.firstOrNull() as? Ring)?.inner as? Ring)?.unit ?: "cm",
        val fixed: Int = 7,
    )

    interface Extension

    @Serializable
    @SerialName("Alpha")
    data class Alpha(
        val zone: String = "eu",
    ) : Extension

    @Serializable
    @SerialName("Gamma")
    data class Gamma(
        val zone: String = "eu",
        val next: Extension? = null,
    ) : Extension

    @Serializable
    data class ExtensionList(
        val extensions: List<Extension>,
        val zone: String = ((extensions.firstOrNull() as? Gamma)?.next as? Gamma)?.zone ?: "eu",
        val fixed: Int = 7,
    )

    @Serializable
    data class ListNode(
        val name: String = "none",
        val children: List<List<ListNode>> = emptyList(),
    ) {
        fun child(): ListNode? = children.firstOrNull()?.firstOrNull()
    }

    @Serializable
    data class ListNodes(
        val nodes: List<List<ListNode>>,
        val label: String =
            nodes
                .firstOrNull()
                ?.firstOrNull()
                ?.child()
                ?.name ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    data class MapNode(
        val name: String = "none",
        val children: Map<String, List<MapNode>> = emptyMap(),
    ) {
        fun child(): MapNode? = children.values.firstOrNull()?.firstOrNull()
    }

    @Serializable
    data class MapNodes(
        val nodes: Map<String, List<MapNode>>,
        val label: String =
            nodes.values
                .firstOrNull()
                ?.firstOrNull()
                ?.child()
                ?.name ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Slot<out T>

    @Serializable
    @SerialName("Filled")
    data class Filled<T>(
        val value: T,
        val label: String = "filled",
    ) : Slot<T>

    @Serializable
    @SerialName("Vacant")
    data class Vacant(
        val label: String = "vacant",
    ) : Slot<Nothing>

    @Serializable
    data class InnerSlot(
        val slot: Slot<Int>? = null,
        val name: String = "none",
    )

    @Serializable
    data class MiddleSlot(
        val slot: Slot<InnerSlot>? = null,
        val name: String = "none",
    )

    @Serializable
    data class OuterSlot(
        val slot: Slot<MiddleSlot>?,
        val shown: String = (((slot as? Filled)?.value?.slot as? Filled)?.value?.slot as? Filled)?.label ?: "filled",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Cost

    /** Its required classes are nested too deeply for a made-up value. */
    @Serializable
    @SerialName("DeepCost")
    data class DeepCost(
        val level: Level1,
        val currency: String = "EUR",
    ) : Cost

    @Serializable
    @SerialName("FlatCost")
    data class FlatCost(
        val amount: Int,
    ) : Cost

    @Serializable
    @SerialName("NoCost")
    data object NoCost : Cost

    @Serializable
    data class CostOrNull(
        val cost: Cost?,
        val currency: String = (cost as? DeepCost)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class RequiredCost(
        val cost: Cost,
        val currency: String = (cost as? DeepCost)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class CostList(
        val costs: List<Cost>,
        val currency: String = (costs.firstOrNull() as? DeepCost)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class OptionalCost(
        val cost: Cost = NoCost,
        val currency: String = (cost as? DeepCost)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class OptionalCostList(
        val costs: List<Cost> = listOf(NoCost),
        val currency: String = (costs.firstOrNull() as? DeepCost)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Event

    @Serializable
    @SerialName("Custom")
    data class Custom(
        val payload: JsonElement,
        val source: String = "api",
    ) : Event

    @Serializable
    @SerialName("Ping")
    data class Ping(
        val at: Int,
    ) : Event

    @Serializable
    @SerialName("Started")
    data object Started : Event

    @Serializable
    data class EventOrNull(
        val event: Event?,
        val source: String = (event as? Custom)?.source ?: "api",
        val fixed: Int = 7,
    )

    @Serializable
    data class OptionalEvent(
        val event: Event = Started,
        val source: String = (event as? Custom)?.source ?: "api",
        val fixed: Int = 7,
    )

    @Serializable
    sealed interface Load

    /** Has more than 256 choices of subclasses. */
    @Serializable
    @SerialName("Crate")
    data class Crate(
        val tiers: ManyTiers,
        val label: String = "crate",
    ) : Load

    @Serializable
    @SerialName("Parcel")
    data class Parcel(
        val weight: Int,
    ) : Load

    @Serializable
    @SerialName("Unloaded")
    data object Unloaded : Load

    @Serializable
    data class OptionalLoad(
        val load: Load = Unloaded,
        val label: String = (load as? Crate)?.label ?: "crate",
        val fixed: Int = 7,
    )

    @Serializable
    data class Line(
        val sku: String,
        val country: String = "US",
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    data class Basket(
        val lines: List<Line>,
    )

    @Serializable
    data class Vendor(
        val country: String = "US",
        val vat: String? = null,
        val rate: Int = if (country == "CZ") 21 else 0,
    ) {
        init {
            require(country != "CZ" || vat != null)
        }
    }

    @Serializable
    data class Reservation(
        val kind: String = "standard",
        val deposit: Int = if (kind == "group") 100 else 0,
        val guarantee: String? = null,
    ) {
        init {
            require(deposit < 50 || guarantee != null)
        }
    }

    @Serializable
    data class Sale(
        val country: String = "US",
        val business: Boolean = false,
        val rate: Int = if (country == "CZ" && business) 0 else 21,
    )

    @Serializable
    data class ClampedLine(
        @Serializable(with = ClampingSerializer::class)
        val amount: Int,
        val country: String,
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    data class ClampedLines(
        val lines: Set<ClampedLine>,
    )

    @Serializable
    data class TaxTree(
        val next: List<TaxTree>,
        val item: Taxed?,
    )

    object ShortTextSerializer : TextSerializer<String>("ShortText", { text -> text.also { require(it.length < 5) } })

    @Serializable
    data class Note(
        val country: String,
        @Serializable(with = ShortTextSerializer::class)
        val note: String = "",
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    data class Notes(
        val notes: List<Note>,
    )

    @Serializable
    data class DailyLimit(
        val limits: Map<String, Int> = mapOf("monthly" to 1000),
        val daily: Int = limits["daily"] ?: 100,
        val fixed: Int = 7,
    )

    @Serializable
    data class ChargeList(
        val charges: List<Charge> = listOf(Gratis),
        val currency: String = (charges.getOrNull(1) as? Levy)?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class Residence(
        val city: String = "Brno",
        val country: String = "CZ",
        val note: String? = null,
    )

    @Serializable
    data class Resident(
        val home: Residence = Residence(note = "hq"),
        val note: String = home.note?.takeIf { home.city == "Praha" } ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    data class CheckedDailyLimit(
        val limits: Map<String, Int> = mapOf("monthly" to 1000),
        val tier: String = "free",
        val daily: Int = limits["daily"] ?: 100,
        val fixed: Int = 7,
    ) {
        init {
            require(tier == "pro" || "daily" !in limits)
        }
    }

    @Serializable
    data class Doc(
        val tags: Map<String, String>,
        val lang: String = tags["lang"] ?: "en",
        val fixed: Int = 7,
    )

    @Serializable
    data class Docs(
        val docs: List<Doc>,
    )

    @Serializable
    sealed interface Method

    @Serializable
    @SerialName("BankPay")
    data class BankPay(
        val account: String = "a",
    ) : Method

    @Serializable
    @SerialName("CardPay")
    data class CardPay(
        val pan: String = "p",
    ) : Method

    @Serializable
    data class Settlement(
        val method: Method,
        val currency: String = "EUR",
    )

    @Serializable
    data class SettlementOrNull(
        val settlement: Settlement?,
        val shown: String = settlement?.takeIf { it.method is CardPay }?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    data class SettlementList(
        val settlements: List<Settlement>,
        val shown: String = settlements.firstOrNull()?.takeIf { it.method is CardPay }?.currency ?: "EUR",
        val fixed: Int = 7,
    )

    @Serializable
    enum class Period { MONTH, WEEK, DAY }

    @Serializable
    data class Quota(
        val amount: Int = 100,
    )

    @Serializable
    data class QuotaByPeriod(
        val limits: Map<Period, Quota>,
        val day: Int = limits[Period.DAY]?.amount ?: 100,
        val fixed: Int = 7,
    )

    @Serializable
    data class QuotaPlan(
        val quotas: Map<Period, Quota>,
    )

    @Serializable
    data class QuotaPlans(
        val plans: List<QuotaPlan>,
        val day: Int =
            plans
                .firstOrNull()
                ?.quotas
                ?.get(Period.DAY)
                ?.amount ?: 100,
        val fixed: Int = 7,
    )

    @Serializable
    data class QuotaByFlag(
        val plans: Map<String, Map<Boolean, Quota>>,
        val day: Int = plans["a"]?.get(true)?.amount ?: 100,
        val fixed: Int = 7,
    )

    @Serializable
    data class Toggle(
        val enabled: Boolean? = null,
    )

    @Serializable
    data class Features(
        val toggles: Map<Period, Toggle>,
    )

    @Serializable
    data class FeatureList(
        val features: List<Features>,
        val daily: Boolean =
            features
                .firstOrNull()
                ?.toggles
                ?.get(Period.DAY)
                ?.enabled ?: true,
        val fixed: Int = 7,
    )

    @JvmInline
    @Serializable
    value class PeriodKey(
        val period: Period,
    )

    @Serializable
    data class QuotaByKey(
        val limits: Map<PeriodKey, Quota>,
        val day: Int = limits[PeriodKey(Period.DAY)]?.amount ?: 100,
        val fixed: Int = 7,
    )

    @Serializable
    data class MixedRates(
        val rates: Map<String, Int>,
        val mixed: Boolean = rates.values.toSet().size > 1,
        val fixed: Int = 7,
    )

    @Serializable
    data class TwoQuotas(
        val limits: Map<Period, Quota>,
        val name: String = "x",
        val fixed: Int = 7,
    ) {
        init {
            require(limits.size <= 2)
        }
    }

    @Serializable
    data class Interval(
        val from: Int = 0,
        val to: Int = 10,
        val fixed: Int = 7,
    ) {
        init {
            require(from < to)
        }
    }

    @Serializable
    data class Window(
        val days: List<Int> = listOf(1),
        val max: Int = 1,
        val step: Int = 5,
        val fixed: Int = 7,
    ) {
        init {
            require(days.size <= max)
        }
    }

    @Serializable
    @SerialName("Contact")
    data class Contact(
        val email: String? = null,
        val phone: String? = null,
        val region: String = "eu-internal-1",
    ) {
        init {
            require(email != null || phone != null)
        }
    }

    @Serializable
    @SerialName("Restricted")
    data class Restricted(
        val name: String,
        val region: String = "eu-internal-1",
    ) {
        init {
            require(region != "eu-internal-1")
        }
    }

    @Serializable
    data class Cargo(
        val id: String,
        val origin: String = "eu-internal-1",
        val weight: Int = 1,
    )

    @Serializable
    data class Delivery(
        val contact: Contact,
        val cargo: Cargo,
    )

    @Serializable
    data class RestrictedDelivery(
        val contact: Restricted,
        val cargo: Cargo,
    )

    /** Cannot be initialized, like one that reads the environment of another machine. */
    object Unavailable {
        val bucket: String = System.getProperty("http4k.openapi.test.unset") ?: error("not set")
    }

    @Serializable
    sealed interface Store

    @Serializable
    @SerialName("CloudStore")
    data class CloudStore(
        val key: String,
        val bucket: String = Unavailable.bucket,
    ) : Store

    @Serializable
    @SerialName("DiskStore")
    data class DiskStore(
        val path: String,
    ) : Store

    @Serializable
    data class RequiredStore(
        val store: Store,
        val fixed: Int = 7,
    )

    @Serializable
    data class OptionalStoreList(
        val stores: List<Store> = emptyList(),
        val fixed: Int = 7,
    )

    /** Calls itself without end for a negative [depth]. */
    @Serializable
    data class Countdown(
        val depth: Int,
        val children: List<Countdown> = if (depth == 0) emptyList() else listOf(Countdown(depth - 1)),
        val fixed: Int = 7,
    )

    @Serializable
    data class Office(
        val country: String = "US",
        val business: Boolean = false,
        val branch: Office? = if (country == "CZ" && business) Office("DE") else null,
    )

    @Serializable
    data class Hub(
        val country: String = "US",
        val free: Int = 10,
        val inner: Hub? = null,
        val rate: Int = if (country == "CZ" && inner?.rate == free) 0 else 21,
    )

    @Serializable
    data class Couple(
        val n: Int = 5,
        val m: Int = 0,
        val next: Couple? = null,
    ) {
        init {
            require(m == 0 || next == null || next.m == 0 || n != next.n)
        }
    }

    /** Puts [replacement] in place of each item that is rejected. */
    abstract class LenientListSerializer<T>(
        private val item: KSerializer<T>,
        private val replacement: List<T>,
    ) : KSerializer<List<T>> {
        private val items = ListSerializer(item)
        override val descriptor: SerialDescriptor = items.descriptor

        override fun serialize(
            encoder: Encoder,
            value: List<T>,
        ) = items.serialize(encoder, value)

        override fun deserialize(decoder: Decoder): List<T> {
            val input = decoder as JsonDecoder
            return input.decodeJsonElement().jsonArray.flatMap { element ->
                runCatching { listOf(input.json.decodeFromJsonElement(item, element)) }.getOrDefault(replacement)
            }
        }
    }

    @Serializable
    data class Weight(
        val n: Int,
    )

    @Serializable
    data class Freight(
        val country: String,
        val checked: Boolean = false,
        val weight: Weight? = null,
        val fixed: Int = if (country == "CZ") weight?.n ?: 7 else 7,
    ) {
        init {
            require(country != "CZ" || checked)
        }
    }

    object SkippingFreights : LenientListSerializer<Freight>(Freight.serializer(), emptyList())

    object NullingFreights : LenientListSerializer<Freight?>(Freight.serializer().nullable, listOf(null))

    @Serializable
    data class SkippedFreights(
        @Serializable(with = SkippingFreights::class)
        val freights: List<Freight>,
    )

    @Serializable
    data class NulledFreights(
        @Serializable(with = NullingFreights::class)
        val freights: List<Freight?>,
    )

    @Serializable
    data class Permit(
        val country: String,
        val id: Long = 0,
        val weight: Weight? = null,
        val fixed: Int = if (country == "CZ") weight?.n ?: 7 else 7,
    ) {
        override fun equals(other: Any?): Boolean = other is Permit && other.id == id

        override fun hashCode(): Int = id.hashCode()
    }

    @Serializable
    data class Permits(
        val permits: Set<Permit>,
    )

    @Serializable
    data class Duty(
        val country: String,
        val fixed: Int = if (country == "CZ") 9 else 7,
    ) {
        init {
            require(country != "CZ" || fixed < 5)
        }
    }

    object SkippingDuties : LenientListSerializer<Duty>(Duty.serializer(), emptyList())

    object ReplacingDuties : LenientListSerializer<Duty>(Duty.serializer(), listOf(Duty("US")))

    @Serializable
    data class SkippedDuties(
        @Serializable(with = SkippingDuties::class)
        val duties: List<Duty>,
    )

    @Serializable
    data class ReplacedDuties(
        @Serializable(with = ReplacingDuties::class)
        val duties: List<Duty>,
    )

    /** Its country is left out of the JSON while it has its default, so a replacement does not show that it has another. */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class HiddenDuty(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val country: String = "US",
        val fixed: Int = if (country == "CZ") 9 else 7,
    ) {
        init {
            require(country != "CZ" || fixed < 5)
        }
    }

    object ReplacingHiddenDuties : LenientListSerializer<HiddenDuty>(HiddenDuty.serializer(), listOf(HiddenDuty()))

    @Serializable
    data class ReplacedHiddenDuties(
        @Serializable(with = ReplacingHiddenDuties::class)
        val duties: List<HiddenDuty>,
    )

    @Serializable
    data class Visa(
        val country: String,
        val n: Int,
        val id: Long = 0,
        val fixed: Int = if (country == "CZ" && n == 0) 9 else 7,
    ) {
        init {
            require(country != "DE" || n != 0)
        }

        override fun equals(other: Any?): Boolean = other is Visa && other.id == id

        override fun hashCode(): Int = id.hashCode()
    }

    object SkippingVisas : KSerializer<Set<Visa>> {
        private object Items : LenientListSerializer<Visa>(Visa.serializer(), emptyList())

        override val descriptor: SerialDescriptor = SetSerializer(Visa.serializer()).descriptor

        override fun serialize(
            encoder: Encoder,
            value: Set<Visa>,
        ) = Items.serialize(encoder, value.toList())

        override fun deserialize(decoder: Decoder): Set<Visa> = Items.deserialize(decoder).toSet()
    }

    @Serializable
    data class SkippedVisas(
        @Serializable(with = SkippingVisas::class)
        val visas: Set<Visa>,
    )

    @Serializable
    data class Toll(
        val country: String = "US",
        val business: Boolean = false,
        val fixed: Int = if (country == "CZ" && business) 9 else 7,
    ) {
        init {
            require(country != "CZ" || !business || fixed < 5)
        }
    }

    object SkippingTolls : LenientListSerializer<Toll>(Toll.serializer(), emptyList())

    @Serializable
    data class SkippedTolls(
        @Serializable(with = SkippingTolls::class)
        val tolls: List<Toll>,
    )

    @Serializable
    data class Stop(
        val name: String,
        val order: Int = 0,
        val weight: Weight? = null,
        val fixed: Int = 7,
    )

    @Serializable
    data class Stops(
        val stops: Set<Stop>,
    )

    @Serializable
    data class HashedStops(
        val stops: HashSet<Stop>,
    )

    @Serializable
    data class Shelf(
        val zone: String,
        val mode: String,
        val n: Int,
        val children: List<Shelf> = emptyList(),
        val rate: Int = if (zone == "CZ" && mode == "food" && n != 5) 9 else 7,
    )

    @Serializable
    data class Folder(
        val id: Int,
        val name: String,
        val children: List<Folder>,
        val color: String = "grey",
    )

    @Serializable
    data class CurrencyCode(
        val code: String,
    ) {
        init {
            require(code.matches(Regex("[A-Z]{3}"))) { "no currency" }
        }
    }

    @Serializable
    data class CodeList(
        val codes: List<CurrencyCode>,
        val fixed: Int = 7,
        val mixed: Boolean = codes.distinct().size > 1,
        val sorted: Boolean = codes == codes.sortedBy { it.code },
        val repeated: Boolean = codes.distinct().size < codes.size,
        val closed: Boolean = codes.firstOrNull() == codes.lastOrNull(),
    )

    @Serializable
    data class CodeMap(
        val codes: Map<String, CurrencyCode>,
        val fixed: Int = 7,
        val mixed: Boolean = codes.values.distinct().size > 1,
        val sorted: Boolean = codes.keys.toList() == codes.keys.sorted(),
    )

    @Serializable
    data class TextList(
        val texts: List<String>,
        val fixed: Int = 7,
        val sorted: Boolean = texts == texts.sorted(),
        val repeated: Boolean = texts.distinct().size < texts.size,
    )

    @Serializable
    data class RequiredCodes(
        val codes: List<CurrencyCode>,
        val fixed: Int = 7,
        val mixed: Boolean = codes.distinct().size > 1,
    ) {
        init {
            require(codes.isNotEmpty()) { "no codes" }
        }
    }

    @Serializable
    data class Priceable(
        val sku: String,
        val size: Size,
        val amount: Int,
    )

    @Serializable
    data class OneSizeOrder(
        val lines: List<Priceable>,
        val fixed: Int = 7,
        val mixed: Boolean = lines.distinctBy { it.sku }.size > 1,
    ) {
        init {
            require(lines.distinctBy { it.size }.size <= 1) { "more than one size" }
        }
    }

    @Serializable
    data class SizeSet(
        val sizes: Set<Size>,
        val fixed: Int = 7,
        val sorted: Boolean = sizes.toList() == sizes.sorted(),
    )

    @Serializable
    data class CodeBySize(
        val codes: Map<Size, CurrencyCode>,
        val fixed: Int = 7,
        val mixed: Boolean = codes.values.distinct().size > 1,
    )

    private class Case(
        val name: String,
        val expected: String,
        val example: Any,
        val type: String,
        val renderer: KotlinxApiRenderer = KotlinxApiRenderer(),
    )

    object ExtensionFormat : ConfigurableKotlinxSerialization({
        serializersModule =
            SerializersModule {
                polymorphic(Extension::class) {
                    subclass(Alpha::class)
                    subclass(Gamma::class)
                }
            }
    })

    object ContextualFormat : ConfigurableKotlinxSerialization({
        serializersModule =
            SerializersModule {
                contextual(Deployment::class, Deployment.serializer())
                contextual(LocalDate::class, DateSerializer)
            }
    })

    @Test
    fun `a default of a sealed subclass is found and one read from that subclass is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Canvas(Circle(1, "mm")))

        assertEquals(parse("""{"type":"string","default":"cm"}"""), property(schemas, "circle", "unit"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Canvas", "caption"))
    }

    @Test
    fun `a default read from the subclass or the presence of a polymorphic value is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Outline(Circle(1), frame = null))

        assertEquals(parse("""{"type":"boolean"}"""), property(schemas, "Outline", "round"))
        assertEquals(parse("""{"type":"boolean"}"""), property(schemas, "Outline", "framed"))
    }

    @Test
    fun `defaults are the constructor values whatever the example holds and the format encodes`() {
        val example = Settings("a", limit = 99, label = "set", size = Size.SMALL, nested = Nested(8))

        for (encodeDefaults in listOf(true, false)) {
            val format = ConfigurableKotlinxSerialization(json = { this.encodeDefaults = encodeDefaults })
            val schemas = definitions(KotlinxApiRenderer(format), example)

            assertEquals(
                parse(
                    """
                    {"limit":{"type":"integer","format":"int32","default":10},
                     "label":{"type":"string","nullable":true,"default":null},
                     "size":{"type":"string","enum":["SMALL","LARGE"],"default":"LARGE"},
                     "nested":{"allOf":[{"${'$'}ref":"#/components/schemas/Nested"}],"default":{"depth":3}},
                     "name":{"type":"string"}}
                    """.trimIndent(),
                ),
                schemas.getValue("Settings").jsonObject.getValue("properties"),
            )
            assertEquals(
                parse("""{"depth":{"type":"integer","format":"int32","default":3}}"""),
                schemas.getValue("Nested").jsonObject.getValue("properties"),
            )
        }
    }

    @Test
    fun `a nested default is found by the first example that holds the nested object`() {
        val renderer = KotlinxApiRenderer()

        val without = definitions(renderer, Holder(null))
        val with = definitions(renderer, Holder(Child("1", "manual")))
        val after = definitions(renderer, Holder(null))

        assertEquals(parse("""{"type":"string"}"""), property(without, "Child", "mode"))
        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(with, "Child", "mode"))
        assertEquals(with, after)
    }

    @Test
    fun `a default that is not a constant is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Varying("a", Size.SMALL))

        assertEquals(parse("""{"type":"integer","format":"int64"}"""), property(schemas, "Varying", "random"))
        assertEquals(parse("""{"type":"integer","format":"int64"}"""), property(schemas, "Varying", "clock"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Varying", "slug"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Varying", "shout"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Varying", "fixed"))
    }

    @Test
    fun `a value that accepts no change leaves out the other defaults`() {
        assertEquals(parse("{}"), defaults(Checked("ok"), "Checked"))
        assertEquals(parse("{}"), defaults(Unfinished("ok"), "Unfinished"))
        assertEquals(parse("{}"), defaults(Vat("CZ"), "Vat"))
        assertEquals(parse("{}"), defaults(Order(Customer("Ada", "CZK")), "Order"))
        assertEquals(parse("""{"currency":"CZK"}"""), defaults(Priced(), "Priced"))
    }

    @Test
    fun `a constructor that throws a checked exception costs only the default`() {
        assertEquals(parse("""{"type":null}"""), defaults(Plugin(), "Plugin"))
        assertEquals(parse("{}"), defaults(Digest("SHA-256"), "Digest"))
    }

    @Test
    fun `a default computed from other values is left out next to constant ones`() {
        val example =
            Computed(
                email = "ada@example.com",
                date = "2026-12-31",
                from = 1,
                to = 5,
                total = 42,
                count = 3,
                tags = listOf("new"),
                text = "t",
                prices = listOf(3, 5),
                labels = mapOf("a" to 1),
                yes = true,
                no = false,
                never = false,
            )

        assertEquals(parse("""{"size":20,"fixed":7}"""), defaults(example, "Computed"))
        assertEquals(parse("""{"left":false,"right":false,"fixed":7}"""), defaults(Flags(), "Flags"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Initialed("Žofie"), "Initialed"))
    }

    @Test
    fun `a default computed from a null or a checked date is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Active(deletedAt = null), "Active"))
        assertEquals(parse("""{"dueDate":null}"""), defaults(Due(), "Due"))
        assertEquals(parse("""{"dueDate":null}"""), defaults(Due(LocalDate.parse("2026-12-31")), "Due"))
    }

    @Test
    fun `a constant default does not depend on the date of the example`() {
        assertEquals(parse("""{"seats":1}"""), defaults(Booking(LocalDate.parse("2026-12-31")), "Booking"))
        assertEquals(parse("""{"seats":1}"""), defaults(Booking(LocalDate.parse("2026-02-05")), "Booking"))
    }

    @Test
    fun `a constant default next to null values of checked text types is found`() {
        assertEquals(parse("""{"seats":1}"""), defaults(Links(parent = null, at = null), "Links"))
    }

    @Test
    fun `a default that two objects of one example disagree on is left out whatever their order`() {
        assertEquals(parse("{}"), defaults(Orders(listOf(Taxed("US"), Taxed("CZ"))), "Taxed"))
        assertEquals(parse("{}"), defaults(Orders(listOf(Taxed("CZ"), Taxed("US"))), "Taxed"))
    }

    @Test
    fun `the order of map entries does not change the document`() {
        val first = TaxedByKey(linkedMapOf("a" to Taxed("US"), "b" to Taxed("CZ")))
        val second = TaxedByKey(linkedMapOf("b" to Taxed("CZ"), "a" to Taxed("US")))
        val renderer = KotlinxApiRenderer()
        val other = KotlinxApiRenderer()

        definitions(renderer, first)
        definitions(other, second)

        assertEquals(definitions(renderer, second), definitions(other, first))
    }

    @Test
    fun `a default is left out when another value cannot be varied`() {
        val shallow = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDepth = 1))

        assertEquals(parse("{}"), defaults(Adopted(owner = null), "Adopted"))
        assertEquals(parse("{}"), defaults(Labelled(Owner("a")), "Labelled", shallow))
    }

    @Test
    fun `a default copied from a value that its serializer corrects is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Clamped(100), "Clamped"))
        assertEquals(parse("{}"), defaults(Corrected("CZK"), "Corrected"))
    }

    @Test
    fun `a default that depends on the last enum entry or subclass is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Planned(Plan.FREE), "Planned"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Subscribed(Basic("a")), "Subscribed"))
    }

    @Test
    fun `a default copied from a property that is never encoded with its default is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Hidden(), "Hidden"))
    }

    @Test
    fun `a default that is no JSON number is left out`() {
        val format = ConfigurableKotlinxSerialization(json = { allowSpecialFloatingPointValues = true })

        assertEquals(parse("""{"min":0.5}"""), defaults(Unbounded(), "Unbounded", KotlinxApiRenderer(format)))
    }

    @Test
    fun `an example that is too large to probe renders without defaults after a bounded number of decodings`() {
        val example = Counters(List(100_000) { Counted(it) })
        counted.set(0)

        assertEquals(parse("{}"), defaults(example, "Counted"))
        assertTrue(counted.get() < 2_000_000, "constructed ${counted.get()} objects")
    }

    @Test
    fun `a default copied from another optional property is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Page())

        assertEquals(parse("""{"type":"integer","format":"int32","default":20}"""), property(schemas, "Page", "size"))
        assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Page", "limit"))
        assertEquals(parse("""{"type":"string","default":"id"}"""), property(schemas, "Page", "sort"))
    }

    @Test
    fun `a default that two examples disagree on is left out whatever the order`() {
        for (examples in listOf(listOf(Taxed("CZ"), Taxed("US")), listOf(Taxed("US"), Taxed("CZ")))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }
            val schemas = definitions(renderer, examples.first())

            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Taxed", "rate"))
        }
    }

    @Test
    fun `an example is not decoded again for a second document`() {
        val renderer = KotlinxApiRenderer()
        val example = Rejecting("a")
        definitions(renderer, example)
        val afterFirst = constructed.get()

        definitions(renderer, example)

        assertEquals(afterFirst, constructed.get())
    }

    @Test
    fun `a default inside the items of a root list body is found`() {
        val schemas = definitions(KotlinxApiRenderer(), listOf(Child("1", "manual")))

        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(schemas, "Child", "mode"))
    }

    @Test
    fun `a deeply nested example of single item lists is read in reasonable time`() {
        val example = (1..40).fold(Chain(emptyList())) { child, _ -> Chain(listOf(child)) }

        val schemas = definitions(KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDepth = 100)), example)

        assertEquals(parse("""{"type":"integer","format":"int32","default":1}"""), property(schemas, "Chain", "mark"))
    }

    @TestFactory
    fun `a deep tree whose objects are all different is read as far as the budget goes`(): List<DynamicTest> {
        /** A folder with four in it, of which the first has four in it as well, down to the level [last]. */
        fun folder(
            last: Int,
            level: Int = 0,
            at: Int = 0,
        ): Folder =
            Folder(
                id = level * 10 + at,
                name = "folder $level/$at",
                children = if (level == last || at > 0) emptyList() else List(4) { folder(last, level + 1, it) },
            )

        return tests(
            Case("eight levels", """{"color":"grey"}""", folder(last = 8), "Folder"),
            Case("too many levels", "{}", folder(last = 13), "Folder"),
        )
    }

    @Test
    fun `a constructor that rejects its own defaults renders the schema without them`() {
        val schemas = definitions(KotlinxApiRenderer(), Strict("a"))

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Strict", "name"))
    }

    @Test
    fun `a default longer than 4096 characters is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Huge())

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Huge", "text"))
        assertEquals(parse("""{"type":"string","default":"s"}"""), property(schemas, "Huge", "short"))
    }

    @Test
    fun `a default read from a nested object is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Tagged(Owner("a"), nick = null))

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Tagged", "label"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Tagged", "shown"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Tagged", "fixed"))
    }

    @Test
    fun `a default read from the size or an entry of a list or map is left out`() {
        for (example in listOf(Cart(listOf("a"), mapOf(1 to "b")), Cart(emptyList(), emptyMap()))) {
            val schemas = definitions(KotlinxApiRenderer(), example)

            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Cart", "count"))
            assertEquals(parse("""{"type":"string"}"""), property(schemas, "Cart", "head"))
            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Cart", "priced"))
            assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Cart", "fixed"))
        }
    }

    @Test
    fun `defaults are found inside list items and map values`() {
        val example = Catalog(listOf(null, Child("1", "manual")), mapOf("a" to Nested(8)))

        val schemas = definitions(KotlinxApiRenderer(), example)

        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(schemas, "Child", "mode"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":3}"""), property(schemas, "Nested", "depth"))
    }

    @Test
    fun `a set that reorders its items still tells the default of the moved item`() {
        val moved = Bag(hashSetOf(Hashed("a", "x"), Hashed("b", "yy")))
        val movedByChange = Ranking(hashSetOf(Ranked("first", "x"), Ranked("second", "x")))

        assertEquals(parse("""{"mode":"auto"}"""), defaults(moved, "Hashed"))
        assertEquals(parse("""{"mode":"auto"}"""), defaults(movedByChange, "Ranked"))
    }

    @Test
    fun `classes that share a schema keep no default they disagree on whatever the order`() {
        val expected =
            parse(
                """{"same":{"type":"integer","format":"int32","default":1},
                    "differs":{"type":"integer","format":"int32"}}""",
            )

        for (examples in listOf(listOf(FirstTwin(), SecondTwin()), listOf(SecondTwin(), FirstTwin()))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }
            val schemas = definitions(renderer, examples.first())

            assertEquals(expected, schemas.getValue("Twin").jsonObject.getValue("properties"))
        }
    }

    @Test
    fun `an item that contradicts a default removes it also after sixteen others`() {
        val items = (1..16).map { Taxed("c$it") } + Taxed("CZ")

        assertEquals(parse("{}"), defaults(items, "Taxed"))
    }

    @Test
    fun `a class keeps its defaults up to 256 different examples and has none beyond`() {
        val atTheLimit = (1..256).map { Child("$it", "manual") }
        val beyond = (1..257).map { Child("$it", "manual") }

        assertEquals(parse("""{"mode":"auto"}"""), defaults(atTheLimit, "Child"))
        assertEquals(parse("{}"), defaults(beyond, "Child"))
    }

    @Test
    fun `a default computed from a value whose other values are all rejected is left out`() {
        assertEquals(parse("{}"), defaults(Business(isCompany = false), "Business"))
        assertEquals(parse("{}"), defaults(Client(Legal.PERSON), "Client"))
        assertEquals(parse("{}"), defaults(Owned("ada"), "Owned"))
    }

    @Test
    fun `a constant default next to a boolean and an enum that accept another value is found`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Switched(active = false, size = Size.SMALL), "Switched"))
    }

    @Test
    fun `a class whose examples are together too large to probe has no defaults whatever their order`() {
        val small = Bulk(0, emptyList())
        val large = (1..200).map { id -> Bulk(id, List(1_000) { "x" }) }

        assertEquals(parse("""{"fixed":7}"""), defaults(large.first(), "Bulk"))
        for (examples in listOf(listOf(small, large), listOf(large, small))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }
            val schemas = definitions(renderer, small)

            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Bulk", "fixed"))
        }
    }

    @Test
    fun `a condition that no tried value meets passes as constant`() {
        assertEquals(parse("""{"rate":0}"""), defaults(Taxed("US"), "Taxed"))
    }

    @Test
    fun `a default read from a coarse clock is written`() {
        assertEquals(setOf("year"), defaults(Dated("a"), "Dated").keys)
    }

    @Test
    fun `a default read from global state is written as it is when rendered`() {
        Region.current = "eu"
        val first = defaults(Deployed("a"), "Deployed")
        Region.current = "us"
        val second = defaults(Deployed("a"), "Deployed")

        assertEquals(parse("""{"region":"eu"}"""), first)
        assertEquals(parse("""{"region":"us"}"""), second)
    }

    @Test
    fun `a constant default is left out next to a value that accepts no change`() {
        assertEquals(parse("{}"), defaults(Subscription("basic"), "Subscription"))
    }

    @Test
    fun `withoutDefault leaves out one default and keeps the others`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("Twin", "same").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        assertEquals(parse("""{"differs":2}"""), defaults(FirstTwin(), "Twin", renderer))
    }

    @Test
    fun `withoutDefaults writes no default and runs no constructor again`() {
        val overrides = SchemaOverrides.Builder().withoutDefaults().build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)
        val example = Rejecting("a")
        val before = constructed.get()

        assertEquals(parse("{}"), defaults(example, "Rejecting", renderer))
        assertEquals(before, constructed.get())
    }

    @Test
    fun `withoutDefault for a property the class does not have fails`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("Twin", "smae").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(FirstTwin(), null, null) }

        assertEquals("Twin: Twin has no property 'smae' whose default withoutDefault could leave out", failure.message)
    }

    @Test
    fun `withoutDefault leaves out every default that holds an object of that class`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("Deployment", "region").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        assertEquals(parse("""{"none":[],"fixed":7}"""), defaults(Stack(), "Stack", renderer))
    }

    @Test
    fun `a default copied from an overridden value that the example changes in part is left out`() {
        val overrides = SchemaOverrides.Builder().type(Deployment::class.java, schema("object")).build()
        val renderer = KotlinxApiRenderer(ContextualFormat, SchemaLimits(), overrides)

        assertEquals(
            parse("""{"on":{"region":"eu-internal","zone":1}}"""),
            defaults(Rollout(Deployment(zone = 2)), "Rollout", renderer),
        )
    }

    @Test
    fun `withoutDefault leaves out a copy of the omitted default taken from an overridden value`() {
        val overrides =
            SchemaOverrides
                .Builder()
                .type(Deployment::class.java, schema("object"))
                .withoutDefault("Deployment", "region")
                .build()
        val renderer = KotlinxApiRenderer(ContextualFormat, SchemaLimits(), overrides)

        assertEquals(parse("{}"), defaults(Rollout(Deployment(zone = 2)), "Rollout", renderer))
    }

    @Test
    fun `a default copied from an overridden map key that the example changes in part is left out`() {
        val overrides = SchemaOverrides.Builder().type(LocalDate::class.java, schema("string")).build()
        val renderer = KotlinxApiRenderer(ContextualFormat, SchemaLimits(), overrides)
        val example = Schedule(mapOf(LocalDate.of(2020, 2, 1) to 1, LocalDate.of(2020, 2, 2) to 2))

        assertEquals(parse("""{"days":{"2020-01-01":1,"2020-01-02":2}}"""), defaults(example, "Schedule", renderer))
    }

    @Test
    fun `a default copied from a type argument that the compiler drops is left out`() {
        val example = Report(Reading(Found(Deployment(zone = 2))))

        assertEquals(setOf("reading"), defaults(example, "Report").keys)
    }

    @Test
    fun `a default copied from an object that is never encoded with its default is left out`() {
        assertEquals(parse("{}"), defaults(Stash(Deployment(zone = 2)), "Stash"))
    }

    @Test
    fun `a default copied from a collection that the example changes only in part is left out`() {
        val eur = Coin("EUR")
        val usd = Coin("USD")

        assertEquals(parse("""{"coins":[{"code":"EUR"}]}"""), defaults(CoinList(listOf(eur, usd)), "CoinList"))
        assertEquals(parse("""{"coins":[{"code":"EUR"}]}"""), defaults(CoinSet(setOf(eur, usd)), "CoinSet"))
        assertEquals(parse("""{"coins":{"a":{"code":"EUR"}}}"""), defaults(CoinMap(mapOf("a" to eur, "b" to usd)), "CoinMap"))
        assertEquals(parse("""{"rates":{"EUR":1}}"""), defaults(Rates(mapOf("EUR" to 1, "USD" to 2)), "Rates"))
    }

    @Test
    fun `withoutDefault leaves out a copy from a collection that the example changes only in part`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("CoinList", "coins").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)
        val example = CoinList(listOf(Coin("EUR"), Coin("USD")))

        assertEquals(parse("{}"), defaults(example, "CoinList", renderer))
    }

    @Test
    fun `a default copied from a value that the example does not have is left out`() {
        assertEquals(parse("""{"coin":{"code":"EUR"}}"""), defaults(MaybeCoin(coin = null), "MaybeCoin"))
        assertEquals(parse("""{"coins":[{"code":"EUR"}]}"""), defaults(CoinList(emptyList()), "CoinList"))
        assertEquals(parse("""{"payment":{"type":"Coin","code":"EUR"}}"""), defaults(Paid(Cash), "Paid"))
    }

    @Test
    fun `a default copied from an item that no accepted change reaches is left out`() {
        assertEquals(parse("{}"), defaults(Channels(listOf(true, false)), "Channels"))
    }

    @Test
    fun `a default read from the size of an empty collection next to a filled one is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Grid(listOf(listOf(1), emptyList())), "Grid"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Groups(mapOf("a" to mapOf("x" to 1), "b" to emptyMap())), "Groups"))
    }

    @Test
    fun `a constant default next to checked numbers in lists of different sizes is found`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Baskets(listOf(listOf(1), listOf(2, 3))), "Baskets"))
    }

    @Test
    fun `a constant default next to properties that are never encoded with their default is found`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Quiet(), "Quiet"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Quiet(debug = true, region = "us"), "Quiet"))
    }

    @Test
    fun `a default copied from a dropped type argument without any encoded property is left out`() {
        assertEquals(setOf("reading"), defaults(SilentReport(), "SilentReport").keys)
    }

    @Test
    fun `a default copied from inside a nested object that is left out is left out`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("Dep", "region").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        assertEquals(parse("{}"), defaults(Stowed(), "Stowed"))
        assertEquals(parse("{}"), defaults(Stowed(), "Stowed", renderer))
    }

    @Test
    fun `a default whose fallback equals the first value tried in an empty place is left out`() {
        assertEquals(parse("""{"custom":null}"""), defaults(Limits(), "Limits"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Hosted(owner = null), "Hosted"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Quoted(emptyList()), "Quoted"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Charged(Free), "Charged"))
        assertEquals(parse("""{"fixed":7}"""), defaults(Table(listOf(listOf(1), emptyList())), "Table"))
    }

    @Test
    fun `a default whose fallback equals the checked value of the example is left out`() {
        assertEquals(parse("""{"coin":null}"""), defaults(NoCoin(Coin("EUR")), "NoCoin"))
    }

    @Test
    fun `constant defaults next to five nulls are found in two hundred examples`() {
        assertEquals(
            parse("""{"first":null,"second":null,"third":null,"fourth":null,"fifth":null,"fixed":7}"""),
            defaults(List(200) { Sparse(it) }, "Sparse"),
        )
    }

    @Test
    fun `an example rejected without its optional properties removes the defaults whatever the order`() {
        val us = Firm("US")
        val cz = Firm("CZ", vat = "CZ1")

        assertEquals(parse("{}"), defaults(listOf(us, cz), "Firm"))
        for (examples in listOf(listOf(us, cz), listOf(cz, us))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }

            assertEquals(parse("{}"), defaults(us, "Firm", renderer))
        }
    }

    @Test
    fun `an example that cannot be decoded at all keeps the defaults of another one`() {
        val renderer = KotlinxApiRenderer()
        definitions(renderer, Holder(Child("1", "manual")))

        val example = Export(LocalDate.parse("2026-12-31"), Child("2", "manual"))

        assertEquals(parse("""{"mode":"auto"}"""), defaults(example, "Child", renderer))
    }

    @Test
    fun `withoutDefault leaves out a default that shows the text of the omitted one`() {
        val overrides = SchemaOverrides.Builder().withoutDefault("Site", "region").build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        assertEquals(
            parse("""{"backup":"us-east","kind":"neutral","fixed":7}"""),
            defaults(Shipment(Site("a", region = "us-east")), "Shipment", renderer),
        )
    }

    @Test
    fun `withoutDefault keeps a default that shares a number or a short part of a text with the omitted one`() {
        val overrides =
            SchemaOverrides
                .Builder()
                .withoutDefault("Site", "code")
                .withoutDefault("Site", "port")
                .build()
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        assertEquals(
            parse(
                """{"target":"eu-internal","origin":"eu-internal","urls":["https://eu-internal.example.com"],
                    "backup":"us-east","kind":"neutral","fixed":7}""",
            ),
            defaults(Shipment(Site("a")), "Shipment", renderer),
        )
    }

    @Test
    fun `a default whose fallback equals that of a later subclass in an empty place is left out`() {
        val fixed = parse("""{"fixed":7}""")

        assertEquals(fixed, defaults(Bill(emptyList()), "Bill"))
        assertEquals(fixed, defaults(Tariff(emptyMap()), "Tariff"))
        assertEquals(fixed, defaults(Tariffs(listOf(emptyMap(), mapOf("EUR" to Gratis))), "Tariffs"))
        assertEquals(fixed, defaults(Tariffs(listOf(emptyMap(), mapOf("EUR" to Levy(1, "USD"), "USD" to Gratis))), "Tariffs"))
        assertEquals(fixed, defaults(Invoice(bearer = null), "Invoice"))
        assertEquals(fixed, defaults(FreeInvoice(emptyList()), "FreeInvoice"))
    }

    @TestFactory
    fun `a default whose fallback equals that of a subclass put inside a made-up value is left out`(): List<DynamicTest> =
        listOf(
            Triple("a nullable value with a default", PaidByOne(payer = null), "PaidByOne"),
            Triple("a null behind a null", PaidByNone(payer = null), "PaidByNone"),
            Triple("a list with a default", PaidByList(payer = null), "PaidByList"),
            Triple("a map with a default", PaidByMap(payer = null), "PaidByMap"),
            Triple("a map of lists of nullable values", PaidByRows(payer = null), "PaidByRows"),
            Triple("three empty collections inside each other", PaidByGrid(payer = null), "PaidByGrid"),
            Triple("a list of nullable objects with a default", PaidByMany(payers = null), "PaidByMany"),
        ).map { (name, example, type) ->
            dynamicTest(name) {
                assertEquals(parse("""{"fixed":7}"""), defaults(example, type))
            }
        }

    @Test
    fun `constant defaults of a sealed type that contains itself are found`() {
        val schemas = definitions(KotlinxApiRenderer(), Garden(Fork(left = Fork(), right = Twig())))

        assertEquals(parse("""{"type":"string","default":"fork"}"""), property(schemas, "Fork", "label"))
        assertEquals(parse("""{"type":"string","default":"twig"}"""), property(schemas, "Twig", "name"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Garden", "fixed"))
    }

    @Test
    fun `a default read from a second made-up value of a type that contains itself is left out`() {
        assertEquals(parse("""{"parent":null,"name":"none","fixed":7}"""), defaults(Lineage(), "Lineage"))
    }

    @Test
    fun `constant defaults next to a sealed type whose subclasses hold each other are found`() {
        val limit = parse("""{"limit":7}""")

        assertEquals(limit, defaults(Query(filter = null), "Query"))
        assertEquals(limit, defaults(Query(AllOf(listOf(Unless(), Wrapped()))), "Query"))
    }

    @Test
    fun `a default next to an empty place for a subclass that accepts no made-up value is left out`() {
        assertEquals(parse("{}"), defaults(Ticket(seat = null), "Ticket"))
    }

    @Test
    fun `a default is kept below eight made-up values inside each other and left out beyond`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(EightShells(first = null), "EightShells"))
        assertEquals(parse("{}"), defaults(NineShells(first = null), "NineShells"))
    }

    @Test
    fun `a default whose fallback equals the value tried in an empty list next to one of nulls is left out`() {
        assertEquals(parse("""{"fixed":7}"""), defaults(Readings(listOf(listOf(null), emptyList())), "Readings"))
    }

    @Test
    fun `a default next to a value with too many choices of subclasses is left out`() {
        assertEquals(parse("{}"), defaults(Bundle(emptyList()), "Bundle"))
    }

    @Test
    fun `constant defaults next to six null objects are found in a page of a hundred items`() {
        assertEquals(
            parse("""{"seller":null,"buyer":null,"agent":null,"owner":null,"notary":null,"witness":null,"fixed":7}"""),
            defaults(Listings(List(100) { Listing(it, "Listing $it") }), "Listing"),
        )
    }

    @Test
    fun `withoutDefault keeps a default that only shares a property or subclass name with the omitted one`() {
        assertEquals(
            parse("""{"billing":{"city":"Brno"},"sort":"city"}"""),
            defaults(Shop(), "Shop", rendererWithout("Shop", "address")),
        )
        assertEquals(parse("""{"sort":"name"}"""), defaults(Labels(), "Labels", rendererWithout("Labels", "texts")))
        assertEquals(parse("""{"kind":"Levy","sort":"currency"}"""), defaults(Till(), "Till", rendererWithout("Till", "charge")))
    }

    @TestFactory
    fun `a default whose fallback equals one inside a made-up value of a type that contains itself is left out`(): List<DynamicTest> =
        tests(
            Case("a null", FIXED, PlantOrNull(plant = null), "PlantOrNull"),
            Case("an empty list", FIXED, PlantList(emptyList()), "PlantList"),
            Case("a null list", FIXED, PlantListOrNull(plants = null), "PlantListOrNull"),
            Case("an empty map", FIXED, PlantMap(emptyMap()), "PlantMap"),
            Case("an empty list in a map", FIXED, PlantMapOfLists(mapOf("a" to emptyList())), "PlantMapOfLists"),
            Case("an optional list", """{"plants":[],"fixed":7}""", OptionalPlantList("a"), "OptionalPlantList"),
            Case("a list in a value class", FIXED, WrappedPlantList(Plants(emptyList())), "WrappedPlantList"),
            Case("a type that contains itself through a class", FIXED, WoodList(emptyList()), "WoodList"),
            Case("a subclass that contains only itself", FIXED, PayeeList(emptyList()), "PayeeList"),
            Case("a discriminator of its own", FIXED, FigureList(emptyList()), "FigureList"),
            Case("open polymorphism", FIXED, ExtensionList(emptyList()), "ExtensionList", KotlinxApiRenderer(ExtensionFormat)),
            Case("lists of lists", FIXED, ListNodes(emptyList()), "ListNodes"),
            Case("maps of lists", FIXED, MapNodes(emptyMap()), "MapNodes"),
            Case("a sealed type with other type arguments", FIXED, OuterSlot(slot = null), "OuterSlot"),
        )

    @TestFactory
    fun `a default next to a value that may be a subclass without a made-up value is left out`(): List<DynamicTest> {
        val overrides = SchemaOverrides.Builder().serialName("kotlinx.serialization.json.JsonElement", schema("object")).build()
        val anyJson = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)

        return tests(
            Case("a null", "{}", CostOrNull(cost = null), "CostOrNull"),
            Case("another subclass", "{}", RequiredCost(NoCost), "RequiredCost"),
            Case("an empty list", "{}", CostList(emptyList()), "CostList"),
            Case("a subclass with an overridden type", "{}", EventOrNull(event = null), "EventOrNull", anyJson),
            Case("two other subclasses", """{"cost":{"type":"NoCost"}}""", OptionalCost(FlatCost(1)), "OptionalCost"),
            Case(
                "two other subclasses in lists",
                """{"costs":[{"type":"NoCost"}]}""",
                OptionalCostList(listOf(FlatCost(1))),
                "OptionalCostList",
            ),
            Case(
                "two others than the one with an overridden type",
                """{"event":{"type":"Started"}}""",
                OptionalEvent(Ping(1)),
                "OptionalEvent",
                anyJson,
            ),
            Case(
                "two others than the one with too many choices",
                """{"load":{"type":"Unloaded"}}""",
                OptionalLoad(Parcel(1)),
                "OptionalLoad",
            ),
        )
    }

    @TestFactory
    fun `a default that some object of the example contradicts is left out`(): List<DynamicTest> {
        val deepTree = (1..20).fold(TaxTree(emptyList(), Taxed("CZ"))) { child, _ -> TaxTree(listOf(child), item = null) }
        val shelves = listOf(Shelf("CZ", "retail", 5), Shelf("US", "food", 5, listOf(Shelf("CZ", "food", 5))))

        return tests(
            Case(
                "by values that others have only one by one",
                """{"children":[]}""",
                Shelf("US", "retail", 5, shelves),
                "Shelf",
            ),
            Case("by an optional value", """{"country":"US"}""", Basket(listOf(Line("a"), Line("b", "CZ"))), "Line"),
            // `vat` is constant, but the given country is rejected without it, which looks the same as a contradiction.
            Case("by two values accepted only together", """{"country":"US"}""", Vendor("CZ", "CZ1"), "Vendor"),
            Case(
                "by a default that its class rejects",
                """{"kind":"standard","guarantee":null}""",
                Reservation("group", deposit = 20),
                "Reservation",
            ),
            Case("by two values that count only together", """{"country":"US","business":false}""", Sale("CZ", true), "Sale"),
            Case(
                "in a set that its serializer reorders",
                "{}",
                ClampedLines(linkedSetOf(ClampedLine(101, "US"), ClampedLine(5, "CZ"))),
                "ClampedLine",
            ),
            Case("deeper than the schema may nest", "{}", deepTree.copy(item = Taxed("US")), "Taxed"),
            Case(
                "next to one that cannot be read back",
                """{"note":""}""",
                Notes(listOf(Note("US", note = "too long"), Note("CZ"))),
                "Note",
            ),
            Case(
                "from inside the property of another one",
                """{"country":"US","business":false}""",
                Office(branch = Office("CZ", business = true, branch = Office())),
                "Office",
            ),
            Case(
                "only while the one inside it keeps its value",
                """{"country":"US","free":10,"inner":null}""",
                Hub("CZ", inner = Hub(rate = 10)),
                "Hub",
            ),
            Case(
                "only when the one inside it changes too",
                """{"country":"US","free":10,"inner":null}""",
                Hub("CZ", free = 21, inner = Hub(rate = 10)),
                "Hub",
            ),
        )
    }

    @TestFactory
    fun `a default that an object lost in the decoding does not show is left out`(): List<DynamicTest> {
        val freights = listOf(Freight("US"), Freight("CZ", checked = true))

        return tests(
            Case("skipped by its list", "{}", SkippedFreights(freights), "Freight"),
            Case("replaced by an ordinary one", "{}", ReplacedDuties(listOf(Duty("US"), Duty("CZ", 3))), "Duty"),
            Case(
                "replaced by one that hides its value",
                "{}",
                ReplacedHiddenDuties(listOf(HiddenDuty("DE"), HiddenDuty("CZ", 3))),
                "HiddenDuty",
            ),
            Case(
                "merged and skipped",
                """{"id":0}""",
                SkippedVisas(linkedSetOf(Visa("US", 5, 1), Visa("CZ", 5, 2), Visa("DE", 5, 3))),
                "Visa",
            ),
            Case("replaced by a null", "{}", NulledFreights(freights), "Freight"),
            // The others are constant, which the objects show when each is decoded without the other one.
            Case(
                "merged with a different one",
                """{"id":0,"weight":null}""",
                Permits(linkedSetOf(Permit("US", 1), Permit("CZ", 2))),
                "Permit",
            ),
            // More than are decoded one by one.
            Case(
                "merged with one of many",
                "{}",
                Permits((1..17).mapTo(LinkedHashSet()) { Permit(if (it == 17) "CZ" else "C$it", it.toLong()) }),
                "Permit",
            ),
            Case(
                "skipped among many",
                "{}",
                SkippedVisas((1..17).mapTo(LinkedHashSet()) { Visa(if (it == 17) "DE" else "C$it", 5, it.toLong()) }),
                "Visa",
            ),
            Case("skipped without its given value", "{}", SkippedDuties(listOf(Duty("US"), Duty("CZ", 3))), "Duty"),
            Case(
                "skipped with and without the default",
                """{"country":"US","business":false}""",
                SkippedTolls(listOf(Toll(), Toll("CZ", business = true, fixed = 3))),
                "Toll",
            ),
        )
    }

    @TestFactory
    fun `constant defaults of objects that all come back are found`(): List<DynamicTest> {
        val stops = """{"order":0,"weight":null,"fixed":7}"""

        return tests(
            Case(
                "in a list that skips none of them",
                """{"country":"US","business":false,"fixed":7}""",
                SkippedTolls(listOf(Toll(), Toll("DE", business = true))),
                "Toll",
            ),
            Case("in a set that merges two of three", stops, Stops(linkedSetOf(Stop("a", 1), Stop("a", 2), Stop("b"))), "Stop"),
            // More than are decoded one by one.
            Case("in a set without an order", stops, HashedStops((1..40).mapTo(HashSet()) { Stop("s$it", it * 37) }), "Stop"),
        )
    }

    @TestFactory
    fun `a default read from inside a value of the example is left out`(): List<DynamicTest> {
        val limits = mapOf("monthly" to 1000, "daily" to 100)
        val onlyLimits = """{"limits":{"monthly":1000},"fixed":7}"""

        return tests(
            Case("an entry of an optional map", onlyLimits, DailyLimit(limits), "DailyLimit"),
            Case(
                "an item of an optional list",
                """{"charges":[{"type":"Gratis"}],"fixed":7}""",
                ChargeList(listOf(Gratis, Levy(5))),
                "ChargeList",
            ),
            Case(
                "a property of an optional object",
                """{"home":{"city":"Brno","country":"CZ","note":"hq"},"fixed":7}""",
                Resident(Residence("Praha")),
                "Resident",
            ),
            Case("a value accepted only with another one", onlyLimits, CheckedDailyLimit(limits, "pro"), "CheckedDailyLimit"),
            Case("a value next to a given one", onlyLimits, CheckedDailyLimit(limits, "pro", daily = 5), "CheckedDailyLimit"),
            Case("an entry in one of two objects", FIXED, Docs(listOf(Doc(emptyMap()), Doc(mapOf("lang" to "en")))), "Doc"),
        )
    }

    @TestFactory
    fun `a default whose fallback equals a value beside a made-up subclass is left out`(): List<DynamicTest> =
        tests(
            Case("a null", FIXED, SettlementOrNull(settlement = null), "SettlementOrNull"),
            Case("an empty list", FIXED, SettlementList(emptyList()), "SettlementList"),
        )

    @TestFactory
    fun `a default whose fallback equals a value under a key that the example does not have is left out`(): List<DynamicTest> {
        val month = mapOf(Period.MONTH to Quota())
        val plans = listOf(QuotaPlan(emptyMap()), QuotaPlan(month))
        val byFlag = mapOf("a" to emptyMap(), "b" to mapOf(false to Quota()))
        val features = listOf(Features(emptyMap()), Features(mapOf(Period.MONTH to Toggle())))

        return tests(
            Case("an empty map", FIXED, QuotaByPeriod(emptyMap()), "QuotaByPeriod"),
            Case("an empty map next to a filled one", FIXED, QuotaPlans(plans), "QuotaPlans"),
            Case("Boolean keys", FIXED, QuotaByFlag(byFlag), "QuotaByFlag"),
            Case("a null in the filled map", FIXED, FeatureList(features), "FeatureList"),
            Case("value class keys", FIXED, QuotaByKey(emptyMap()), "QuotaByKey"),
            Case("a filled map", FIXED, QuotaByPeriod(month), "QuotaByPeriod"),
            Case("a filled map with value class keys", FIXED, QuotaByKey(mapOf(PeriodKey(Period.MONTH) to Quota())), "QuotaByKey"),
            Case("another value under a new key", FIXED, MixedRates(mapOf("EUR" to 1)), "MixedRates"),
        )
    }

    @TestFactory
    fun `constant defaults next to values that are checked together are found`(): List<DynamicTest> =
        tests(
            // `to` is constant too, but the given `from` is rejected with it.
            Case("a range", """{"from":0,"fixed":7}""", Interval(20, 30), "Interval"),
            // No longer list is accepted beside the default `max`, so any other default may depend on the size.
            Case("a limited list", """{"days":[1]}""", Window(), "Window"),
            Case("a limited list that needs its limit", """{"days":[1]}""", Window(listOf(1, 2), 3, 6), "Window"),
            Case("a map of at most two keys", """{"name":"x","fixed":7}""", TwoQuotas(mapOf(Period.MONTH to Quota())), "TwoQuotas"),
            Case("two objects that may not have it both", """{"n":5,"m":0,"next":null}""", Couple(1, 1, Couple(2, 1)), "Couple"),
        )

    @TestFactory
    fun `a default that compares the entries of a collection is left out`(): List<DynamicTest> {
        val euro = CurrencyCode("EUR")
        val dollar = CurrencyCode("USD")
        val pound = CurrencyCode("GBP")
        val sizes = mapOf(Size.SMALL to euro, Size.LARGE to euro)

        return tests(
            Case("one checked item", FIXED, CodeList(listOf(euro)), "CodeList"),
            Case("two checked items", FIXED, CodeList(listOf(euro, dollar)), "CodeList"),
            Case("a checked map value", FIXED, CodeMap(mapOf("a" to euro)), "CodeMap"),
            Case("free texts", FIXED, TextList(listOf("a", "b")), "TextList"),
            Case("three items of a list that may not be empty", FIXED, RequiredCodes(listOf(euro, dollar, pound)), "RequiredCodes"),
            Case("items that have to share a value", FIXED, OneSizeOrder(listOf(Priceable("a", Size.SMALL, 5))), "OneSizeOrder"),
            Case("a set of every enum value", FIXED, SizeSet(linkedSetOf(Size.SMALL, Size.LARGE)), "SizeSet"),
            Case("a map with every enum key", FIXED, CodeBySize(sizes), "CodeBySize"),
        )
    }

    @TestFactory
    fun `withoutDefault leaves out the omitted text also when its class needs an optional value`(): List<DynamicTest> =
        tests(
            Case(
                "accepted without the omitted one",
                """{"weight":1}""",
                Delivery(Contact(email = "a@b.c"), Cargo("a")),
                "Cargo",
                rendererWithout("Contact", "region"),
            ),
            Case(
                "rejected without the omitted one",
                """{"weight":1}""",
                RestrictedDelivery(Restricted("a", "us"), Cargo("a")),
                "Cargo",
                rendererWithout("Restricted", "region"),
            ),
        )

    @TestFactory
    fun `a made-up value that ends in an Error costs only defaults`(): List<DynamicTest> =
        tests(
            Case("a class that cannot be initialized", "{}", RequiredStore(DiskStore("a")), "RequiredStore"),
            Case("the same class once more", """{"stores":[]}""", OptionalStoreList(), "OptionalStoreList"),
            Case("a constructor that calls itself without end", FIXED, Countdown(2), "Countdown"),
        )

    private fun tests(vararg cases: Case): List<DynamicTest> =
        cases.map { case ->
            dynamicTest(case.name) {
                assertEquals(parse(case.expected), defaults(case.example, case.type, case.renderer))
            }
        }

    private fun rendererWithout(
        type: String,
        property: String,
    ): KotlinxApiRenderer {
        val overrides = SchemaOverrides.Builder().withoutDefault(type, property).build()
        return KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(), overrides)
    }

    private fun schema(type: String): JsonObject = JsonObject(mapOf("type" to JsonPrimitive(type)))

    /** The defaults in the schema called [type] of a document with [example], by property. */
    private fun defaults(
        example: Any,
        type: String,
        renderer: KotlinxApiRenderer = KotlinxApiRenderer(),
    ): JsonObject {
        val properties =
            definitions(renderer, example)
                .getValue(type)
                .jsonObject
                .getValue("properties")
                .jsonObject
        return JsonObject(properties.filterValues { "default" in it.jsonObject }.mapValues { it.value.jsonObject.getValue("default") })
    }

    private fun definitions(
        renderer: KotlinxApiRenderer,
        example: Any,
    ): Map<String, JsonElement> {
        val schema = renderer.toSchema(example, null, null)
        val definitions = JsonSchemaAccess.definitions(schema)
        return JsonSchemaAccess.definitionOrder(schema).associateWith(definitions::getValue)
    }

    private fun property(
        schemas: Map<String, JsonElement>,
        type: String,
        name: String,
    ): JsonElement =
        schemas
            .getValue(type)
            .jsonObject
            .getValue("properties")
            .jsonObject
            .getValue(name)

    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)
}
