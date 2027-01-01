package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.modules.SerializersModule
import org.http4k.format.ConfigurableKotlinxSerialization
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Defaults of classes that have a required value of a contextual serializer, which is changed as its JSON scalar. */
class ContextualDefaultsTest {
    data class Money(
        val amount: String,
        val currency: String,
    ) {
        val decimals: Int get() = amount.substringAfter('.', "").length

        override fun toString(): String = "$amount $currency"
    }

    /** Has no contextual serializer in the module, so its own one is used. */
    @Serializable(with = RateText::class)
    data class Rate(
        val percent: String,
    )

    object RateText : TextSerializer<Rate>("probe.Rate", Rate::percent, ::Rate)

    /** Accepts any currency of three capital letters. */
    object AnyCurrency : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "[A-Z]{3}") })

    object EuroOnly : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "EUR") })

    /** Writes the same text for every value. */
    object Constant : TextSerializer<Money>("probe.Money", { "1 EUR" }, { money(it, "[A-Z]{3}") })

    object DateText : TextSerializer<LocalDate>("probe.Date", LocalDate::toString, LocalDate::parse)

    object InstantText : TextSerializer<Instant>("probe.Instant", Instant::toString, Instant::parse)

    object IdText : TextSerializer<UUID>("probe.Id", UUID::toString, UUID::fromString)

    abstract class TextSerializer<T>(
        name: String,
        private val write: (T) -> String,
        private val read: (String) -> T,
    ) : KSerializer<T> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: T,
        ) = encoder.encodeString(write(value))

        override fun deserialize(decoder: Decoder): T = read(decoder.decodeString())
    }

    data class Count(
        val value: Int,
    )

    object CountNumber : KSerializer<Count> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Count", PrimitiveKind.INT)

        override fun serialize(
            encoder: Encoder,
            value: Count,
        ) = encoder.encodeInt(value.value)

        override fun deserialize(decoder: Decoder): Count = Count(decoder.decodeInt())
    }

    data class Flag(
        val on: Boolean,
    )

    object FlagBoolean : KSerializer<Flag> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Flag", PrimitiveKind.BOOLEAN)

        override fun serialize(
            encoder: Encoder,
            value: Flag,
        ) = encoder.encodeBoolean(value.on)

        override fun deserialize(decoder: Decoder): Flag = Flag(decoder.decodeBoolean())
    }

    /** Written as an object, which no single change reaches. */
    object MoneyObject : KSerializer<Money> {
        private val fields = Fields.serializer()

        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Money", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: Money,
        ) = encoder.encodeSerializableValue(fields, Fields(value.amount, value.currency))

        override fun deserialize(decoder: Decoder): Money = decoder.decodeSerializableValue(fields).let { Money(it.amount, it.currency) }

        @Serializable
        data class Fields(
            val amount: String,
            val currency: String,
        )
    }

    @Serializable
    data class Priced(
        @Contextual val total: Money,
        val priority: Int = 1,
    )

    @Serializable
    data class Derived(
        @Contextual val total: Money,
        val priority: Int = 1,
        val amount: String = total.amount,
        val currency: String = total.currency,
        val decimals: Int = total.amount.substringAfter('.', "").length,
    )

    @Serializable
    data class Dated(
        @Contextual val date: LocalDate,
        val priority: Int = 1,
        val year: Int = date.year,
        val century: Int = date.year / 100,
    )

    @Serializable
    data class Logged(
        @Contextual val at: Instant,
        val priority: Int = 1,
    )

    @Serializable
    data class Identified(
        @Contextual val id: UUID,
        val priority: Int = 1,
    )

    @Serializable
    data class Counted(
        @Contextual val count: Count,
        val priority: Int = 1,
        val twice: Int = count.value * 2,
    )

    @Serializable
    data class Flagged(
        @Contextual val flag: Flag,
        val priority: Int = 1,
        val on: Boolean = flag.on,
    )

    @Serializable
    data class Optional(
        @Contextual val total: Money = Money("1", "EUR"),
        val priority: Int = 1,
    )

    @Serializable
    data class Nullable(
        @Contextual val total: Money?,
        val priority: Int = 1,
    )

    @Serializable
    data class Listed(
        val totals: List<
            @Contextual Money,
        >,
        val priority: Int = 1,
    )

    @Serializable
    data class Keyed(
        val totals: Map<
            @Contextual Money,
            Int,
        >,
        val priority: Int = 1,
    )

    @Serializable
    data class Basket(
        val items: List<Priced>,
    )

    @Serializable
    @SerialName("probe.Market")
    data class Market(
        val region: String = "eu-1",
    )

    @Serializable
    data class Sale(
        @Contextual val total: Money,
        val market: Market,
        val fallback: String = "eu-1",
        val priority: Int = 1,
    )

    @Serializable
    data class Footer(
        val label: String = "thanks",
    )

    @Serializable
    data class Invoice(
        val lines: List<Priced>,
        val footer: Footer,
    )

    object DollarOnly : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "\\$") })

    /** Writes the currency before the amount, whose sign is then inside the text. */
    object CurrencyFirst : TextSerializer<Money>(
        "probe.Money",
        { "${it.currency} ${it.amount}" },
        { text -> money(text.split(' ').reversed().joinToString(" "), "[A-Z]{3}") },
    )

    object AnyCase : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "[A-Za-z]{3}") })

    object ZonedText : TextSerializer<OffsetDateTime>("probe.Zoned", OffsetDateTime::toString, OffsetDateTime::parse)

    @Serializable
    data class Symbolic(
        @Contextual val total: Money,
        val priority: Int = 1,
        val symbol: String = total.currency,
    )

    @Serializable
    data class Refunded(
        @Contextual val total: Money,
        val priority: Int = 1,
        val refund: Boolean = total.amount.startsWith("-"),
    )

    @Serializable
    data class Cased(
        @Contextual val total: Money,
        val priority: Int = 1,
        val upper: Boolean = total.currency == total.currency.uppercase(),
    )

    @Serializable
    data class Zoned(
        @Contextual val at: OffsetDateTime,
        val priority: Int = 1,
        val zone: String = at.offset.id,
    )

    @Serializable
    data class Ordered(
        val lines: List<Priced>,
        val bulk: Boolean = lines.size > 1,
    )

    @Serializable
    data class Code(
        val code: String,
    ) {
        init {
            require(code.matches(Regex("[A-Z]{3}"))) { "not a code" }
        }
    }

    @Serializable
    data class Coded(
        val lines: List<Code>,
        val bulk: Boolean = lines.size > 1,
    )

    @Serializable
    data class Mapped(
        val lines: Map<String, Priced>,
        val bulk: Boolean = lines.size > 1,
    )

    @Serializable
    data class Distinct(
        val lines: Set<Priced>,
        val bulk: Boolean = lines.size > 1,
    )

    @Serializable
    data class Single(
        val names: List<String>,
        val priority: Int = 1,
    ) {
        init {
            require(names.size <= 1) { "one name" }
        }
    }

    @Serializable
    data class Charged(
        @Contextual val total: Money,
        val priority: Int = 1,
        val free: Boolean = total.amount.toDouble() == 0.0,
        val expensive: Boolean = total.amount.toDouble() > 10_000,
    )

    @Serializable
    data class Scheduled(
        @Contextual val date: LocalDate,
        @Contextual val at: Instant,
        @Contextual val zoned: OffsetDateTime,
        val priority: Int = 1,
        val leap: Boolean = date.isLeapYear,
        val whole: Boolean = at.nano == 0,
        val utc: Boolean = zoned.offset == ZoneOffset.UTC,
    )

    @Serializable
    data class Exchanged(
        @Contextual val from: Money,
        @Contextual val to: Money,
        val priority: Int = 1,
        val foreign: Boolean = from.currency != to.currency,
        val same: Boolean = from == to,
        val different: Int = setOf(from, to).size,
        val unlessSame: Int = if (from == to) 0 else from.decimals,
        val whenSame: Int = if (from == to) from.decimals else 0,
    )

    @Serializable
    data class Converted(
        @Contextual val from: Money,
        @Contextual val to: Money,
        val priority: Int = 1,
    ) {
        init {
            require(from != to) { "nothing to convert" }
        }
    }

    @Serializable
    data class Offered(
        val price: Priced?,
        val priority: Int = 1,
        val decimals: Int = price?.total?.decimals ?: 0,
    )

    @Serializable
    data class Shopped(
        val lines: List<Priced>,
        val priority: Int = 1,
        val decimals: Int = lines.firstOrNull()?.total?.decimals ?: 0,
    )

    @Serializable
    data class Checked(
        @Contextual val total: Money,
        val priority: Int = 1,
    ) {
        init {
            require(total.amount.toDouble() > 0) { "nothing to pay" }
        }
    }

    @Serializable
    data class CheckedExpress(
        @Contextual val total: Money,
        val express: Boolean,
        val priority: Int = 1,
    ) {
        init {
            if (express) require(total.amount.toDouble() > 0) { "nothing to pay" }
        }
    }

    @Serializable
    data class Remembered(
        @Contextual val total: Money,
        val priority: Int = 1,
    ) {
        @Transient
        val decimals: Int = total.decimals
    }

    @Serializable
    data class Computed(
        @Contextual val total: Money,
        val priority: Int = 1,
    ) {
        val decimals: Int = total.decimals
    }

    @Serializable
    @JvmInline
    value class Price(
        @Contextual val money: Money,
    )

    @Serializable
    data class Wrapped(
        val price: Price,
        val priority: Int = 1,
    )

    @Serializable
    data class Rated(
        @Contextual val rate: Rate,
        val priority: Int = 1,
    )

    @Serializable
    data class CheckedSum(
        @Contextual val sum: Money,
        val items: List<Priced>,
    ) {
        init {
            require(sum.amount.toDouble() > 0) { "nothing to pay" }
        }
    }

    @Serializable
    data class CheckedItems(
        val items: List<Priced>,
    ) {
        init {
            require(items.all { it.total.amount.toDouble() > 0 }) { "nothing to pay" }
        }
    }

    @Serializable
    data class Regional(
        @Contextual val total: Money,
        val priority: Int = 1,
        val region: String = "eu",
        val decimals: Int = if (region == "eu") total.decimals else 0,
    )

    @Serializable
    data class Domestic(
        @Contextual val total: Money,
        val priority: Int = 1,
        val region: String = "us",
        val decimals: Int = if (region == "eu") total.decimals else 0,
    )

    enum class Delivery { PICKUP, LOCAL, ABROAD }

    @Serializable
    data class Shipped(
        @Contextual val total: Money,
        val express: Boolean,
        val insured: Boolean,
        val delivery: Delivery,
        val notes: List<String>,
        val priority: Int = 1,
        val fragile: Boolean = false,
        val byFlag: Int = if (express) total.decimals else 0,
        val byDefaultFlag: Int = if (fragile) total.decimals else 0,
        val byEnum: Int = if (delivery == Delivery.ABROAD) total.decimals else 0,
        val whenEmpty: Int = if (notes.isEmpty()) total.decimals else 0,
        val byTwoFlags: Int = if (express && insured) total.decimals else 0,
    )

    @Serializable
    data class Numbered(
        @Contextual val total: Money,
        val count: Int = 7,
        val decimals: Int = if (count == 1) total.decimals else 0,
    )

    @Serializable
    data class Lined(
        @Contextual val total: Money,
        val lines: List<Int>,
        val priority: Int = 1,
        val decimals: Int = if (lines.size == 1) total.decimals else 0,
    )

    @Serializable
    data class Tariffed(
        @Contextual val total: Money,
        val rates: Map<Delivery, Int>,
        val priority: Int = 1,
        val decimals: Int = if (rates.isEmpty()) total.decimals else 0,
    )

    @Serializable
    data class Sorted(
        @Contextual val total: Money,
        val lines: List<Int>,
        val priority: Int = 1,
        val decimals: Int = if (lines != lines.sorted()) total.decimals else 0,
    )

    @Serializable
    data class Article(
        val name: String,
        val count: Int,
    )

    @Serializable
    data class Repeated(
        @Contextual val total: Money,
        val items: List<Article>,
        val priority: Int = 1,
        val decimals: Int = if (items.distinct().size < items.size) total.decimals else 0,
    )

    @Serializable
    data class Parcel(
        @Contextual val total: Money,
        val delivery: Delivery,
        val heavy: Boolean,
        val priority: Int = 1,
        val decimals: Int = if (delivery == Delivery.ABROAD) total.decimals else 0,
    ) {
        init {
            require(!(heavy && delivery == Delivery.ABROAD)) { "too heavy to go abroad" }
        }
    }

    @Serializable
    data class Shipment(
        val parcels: List<Parcel>,
    )

    /** Reads every number below three as three. */
    object AtLeastThree : KSerializer<Int> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.AtLeastThree", PrimitiveKind.INT)

        override fun serialize(
            encoder: Encoder,
            value: Int,
        ) = encoder.encodeInt(value)

        override fun deserialize(decoder: Decoder): Int = decoder.decodeInt().coerceAtLeast(3)
    }

    @Serializable
    data class Packed(
        @Contextual val total: Money,
        @Serializable(with = AtLeastThree::class) val count: Int,
        val priority: Int = 1,
        val decimals: Int = if (count == 3) total.decimals else 0,
    )

    @Serializable
    data class Tallied(
        @Contextual val total: Money,
        val priority: Int = 1,
        val decimals: Int = total.decimals,
    )

    /** Leaves out each item that is rejected. */
    object SkippingTallied : DefaultValuesTest.LenientListSerializer<Tallied>(Tallied.serializer(), emptyList())

    @Serializable
    data class Hamper(
        @Serializable(with = SkippingTallied::class) val items: List<Tallied>,
    )

    @Serializable
    data class Routed(
        @Contextual val total: Money,
        val priority: Int = 1,
        val region: String = "us",
        val zone: String = "a",
        val decimals: Int = if (region == "eu" && zone == "b") total.decimals else 0,
    )

    @Serializable
    data class Charging(
        @Contextual val from: Money,
        @Contextual val to: Money,
        @Contextual val fee: Count,
        val priority: Int = 1,
        val charged: Int = if (from == to) fee.value else 0,
    )

    @Serializable
    data class Waived(
        @Contextual val from: Money,
        @Contextual val to: Money,
        val express: Boolean,
        val priority: Int = 1,
        val fee: Int = if (express && from == to) from.decimals else 0,
    )

    @Serializable
    data class Surcharged(
        @Contextual val from: Money,
        @Contextual val to: Money,
        val express: Boolean = false,
        val priority: Int = 1,
        val fee: Int = if (express && from == to) from.decimals else 0,
    )

    @Serializable
    data class Settled(
        @Contextual val from: Money,
        @Contextual val to: Money,
        val strict: Boolean,
        val priority: Int = 1,
        val fee: Int = if (from == to) from.decimals else 0,
    ) {
        init {
            require(!(strict && from == to)) { "a strict one needs two different values" }
        }
    }

    @Serializable
    data class Ledger(
        val entries: List<Settled>,
    )

    @Serializable
    data class Rushed(
        @Contextual val total: Money,
        val rush: Boolean,
        val level: Int,
        val priority: Int = 1,
        val decimals: Int = if (rush && level == 7) total.decimals else 0,
    )

    /** Leaves out each item that is rejected. */
    object SkippingRushed : DefaultValuesTest.LenientListSerializer<Rushed>(Rushed.serializer(), emptyList())

    @Serializable
    data class Crate(
        val main: Rushed,
        @Serializable(with = SkippingRushed::class) val items: List<Rushed>,
    )

    @Serializable
    data class Manifest(
        @Serializable(with = SkippingRushed::class) val items: List<Rushed>,
    ) {
        init {
            require(items.isNotEmpty()) { "a manifest needs an item" }
        }
    }

    @Serializable
    data class Printed(
        @Contextual val total: Money,
        val priority: Int = 1,
        val label: String = "$total",
        val code: String = label.substring(5, 8),
    )

    object EuroOrDollar : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "EUR|USD") })

    object CapitalLetters : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { money(it, "\\p{Lu}{3}") })

    object TimeText : TextSerializer<LocalTime>("probe.Time", LocalTime::toString, LocalTime::parse)

    @Serializable
    data class Negative(
        @Contextual val total: Money,
        val priority: Int = 1,
        val refund: Boolean = "$total".contains("-"),
    )

    @Serializable
    data class Free(
        @Contextual val total: Money,
        val priority: Int = 1,
        val free: Boolean = total == Money("0", "EUR"),
    )

    @Serializable
    data class Started(
        @Contextual val start: LocalTime,
        val priority: Int = 1,
        val allDay: Boolean = start == LocalTime.MIDNIGHT,
    )

    @Test
    fun `a default beside a required contextual text is written`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Priced(Money("1250", "EUR")), "Priced"))
        assertEquals(parse("""{"priority":1}"""), defaults(Priced(Money("1250", "KČS")), "Priced", renderer(CapitalLetters)))
    }

    @Test
    fun `a default copied from a part of a contextual text or from its length is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Derived(Money("12.50", "EUR")), "Derived"))
    }

    @Test
    fun `a text with a part that no accepted change replaces leaves out the other defaults`() {
        assertEquals(parse("{}"), defaults(Priced(Money("1250", "EUR")), "Priced", renderer(EuroOnly)))
        assertEquals(parse("{}"), defaults(Priced(Money("9", "EUR")), "Priced", renderer(EuroOnly)))
    }

    @Test
    fun `a serializer that always writes the same text leaves out the other defaults`() {
        assertEquals(parse("{}"), defaults(Priced(Money("1250", "EUR")), "Priced", renderer(Constant)))
    }

    @Test
    fun `defaults beside contextual dates, identifiers, numbers and booleans are written unless derived from them`() {
        val date = LocalDate.of(2019, 3, 4)
        val at = Instant.parse("2020-01-02T03:04:05.123Z")
        val id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
        val unrelated = parse("""{"priority":1}""")

        assertEquals(unrelated, defaults(Dated(date), "Dated"))
        assertEquals(unrelated, defaults(Logged(at), "Logged"))
        assertEquals(unrelated, defaults(Zoned(OffsetDateTime.parse("2020-01-02T03:04:05+02:00")), "Zoned"))
        assertEquals(unrelated, defaults(Identified(id), "Identified"))
        assertEquals(unrelated, defaults(Counted(Count(42)), "Counted"))
        assertEquals(unrelated, defaults(Flagged(Flag(true)), "Flagged"))
    }

    @Test
    fun `a contextual value that is not a required readable scalar leaves out the other defaults`() {
        val money = Money("1250", "EUR")
        val none = parse("{}")

        // Its own default is the constructor's value; the one of `priority` is what goes.
        assertEquals(parse("""{"total":"1 EUR"}"""), defaults(Optional(money), "Optional"))
        assertEquals(none, defaults(Nullable(money), "Nullable"))
        assertEquals(none, defaults(Listed(listOf(money)), "Listed"))
        assertEquals(none, defaults(Keyed(mapOf(money to 1)), "Keyed"))
        assertEquals(none, defaults(Priced(money), "Priced", renderer(MoneyObject, "object")))
        assertEquals(none, defaults(Priced(Money("1".repeat(61), "EUR")), "Priced"))
    }

    @Test
    fun `items with different contextual values keep their unrelated default`() {
        val basket = Basket(listOf(Priced(Money("1250", "EUR")), Priced(Money("9", "USD"))))

        assertEquals(parse("""{"priority":1}"""), defaults(basket, "Priced"))
    }

    @Test
    fun `items whose contextual values are neighbours keep their unrelated default`() {
        val three = Basket(List(3) { Priced(Money("${1250 + it}", "EUR")) })
        val many = Basket(List(200) { Priced(Money("${1000 + it}", "EUR")) })

        assertEquals(parse("""{"priority":1}"""), defaults(three, "Priced"))
        assertEquals(parse("""{"priority":1}"""), defaults(many, "Priced"))
    }

    @Test
    fun `a part that no accepted change replaces in any item leaves out the other defaults`() {
        val basket = Basket(listOf(Priced(Money("25", "EUR")), Priced(Money("130", "USD"))))

        assertEquals(parse("{}"), defaults(basket, "Priced", renderer(EuroOrDollar)))
    }

    @Test
    fun `a default that compares a contextual value with zero is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Free(Money("1250", "EUR")), "Free"))
        assertEquals(parse("""{"priority":1}"""), defaults(Started(LocalTime.of(9, 30)), "Started"))
    }

    @Test
    fun `a default that tells a minus after other text is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Negative(Money("-5", "EUR")), "Negative", renderer(CurrencyFirst)))
    }

    @Test
    fun `a default copied from a symbol that no change replaces is left out`() {
        assertEquals(parse("{}"), defaults(Symbolic(Money("12.50", "$")), "Symbolic", renderer(DollarOnly)))
    }

    @Test
    fun `a default that tells whether a contextual text starts with a minus is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Refunded(Money("-5", "EUR")), "Refunded"))
    }

    @Test
    fun `a default that tells the letter case of a contextual text is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Cased(Money("1250", "EUR")), "Cased", renderer(AnyCase)))
    }

    @Test
    fun `a default copied from the zone of a contextual date and time is left out`() {
        val at = OffsetDateTime.parse("2020-01-02T03:04:05Z")

        assertEquals(parse("""{"priority":1}"""), defaults(Zoned(at), "Zoned"))
    }

    @Test
    fun `a default that depends on the size of a list of checked items is left out`() {
        assertEquals(parse("{}"), defaults(Ordered(listOf(Priced(Money("1250", "EUR")))), "Ordered"))
        assertEquals(parse("{}"), defaults(Coded(listOf(Code("EUR"))), "Coded"))
    }

    @Test
    fun `a default that depends on the size of a map of checked items is left out`() {
        val lines = mapOf("first" to Priced(Money("1250", "EUR")))

        assertEquals(parse("{}"), defaults(Mapped(lines), "Mapped"))
    }

    @Test
    fun `a default that depends on the size of a set of checked items is left out`() {
        assertEquals(parse("{}"), defaults(Distinct(setOf(Priced(Money("1250", "EUR")))), "Distinct"))
    }

    @Test
    fun `a list that accepts no larger size leaves out the other defaults`() {
        assertEquals(parse("{}"), defaults(Single(listOf("a")), "Single"))
    }

    @Test
    fun `withoutDefault beside a contextual value also leaves out a copy of the omitted text`() {
        val overrides = overrides("string").withoutDefault("probe.Market", "region").build()
        val renderer = KotlinxApiRenderer(format(AnyCurrency), SchemaLimits(), overrides)

        assertEquals(parse("""{"priority":1}"""), defaults(Sale(Money("1250", "EUR"), Market()), "Sale", renderer))
    }

    @Test
    fun `a long list of contextual values leaves the defaults of the other classes`() {
        val invoice = Invoice(List(200) { Priced(Money("${1000 + it}", "EUR")) }, Footer())

        assertEquals(parse("""{"label":"thanks"}"""), defaults(invoice, "Footer"))
    }

    @Test
    fun `a default that reads a contextual value is left out although no changed value moves it`() {
        val unrelated = parse("""{"priority":1}""")
        val scheduled =
            Scheduled(
                LocalDate.of(2019, 3, 4),
                Instant.parse("2020-01-02T03:04:05Z"),
                OffsetDateTime.parse("2020-01-02T03:04:05+02:00"),
            )

        assertEquals(unrelated, defaults(Derived(Money("1250", "EUR")), "Derived"))
        assertEquals(unrelated, defaults(Refunded(Money("-5", "EUR")), "Refunded", renderer(CurrencyFirst)))
        assertEquals(unrelated, defaults(Charged(Money("1250", "EUR")), "Charged"))
        assertEquals(unrelated, defaults(Charged(Money("12.50", "EUR")), "Charged"))
        assertEquals(unrelated, defaults(scheduled, "Scheduled"))
    }

    @Test
    fun `a default that compares two contextual values is left out`() {
        val exchanged = Exchanged(Money("1250", "EUR"), Money("12.50", "USD"))
        val alike = Exchanged(Money("1250", "EUR"), Money("1250", "EUR"))

        assertEquals(parse("""{"priority":1}"""), defaults(exchanged, "Exchanged"))
        assertEquals(parse("""{"priority":1}"""), defaults(alike, "Exchanged"))
    }

    @Test
    fun `a check that two contextual values differ keeps the unrelated default`() {
        val converted = Converted(Money("1250", "EUR"), Money("12.50", "USD"))

        assertEquals(parse("""{"priority":1}"""), defaults(converted, "Converted"))
    }

    @Test
    fun `a contextual value inside another object leaves out the other defaults`() {
        val priced = Priced(Money("1250", "EUR"))

        assertEquals(parse("{}"), defaults(Offered(priced), "Offered"))
        assertEquals(parse("{}"), defaults(Shopped(listOf(priced)), "Shopped"))
    }

    @Test
    fun `a constructor that reads a contextual value leaves out all defaults`() {
        val total = Money("1250", "EUR")
        val none = parse("{}")

        assertEquals(none, defaults(Checked(total), "Checked"))
        assertEquals(none, defaults(CheckedExpress(total, express = false), "CheckedExpress"))
        assertEquals(none, defaults(Remembered(total), "Remembered"))
        assertEquals(none, defaults(CheckedItems(listOf(Priced(total))), "Priced"))
    }

    @Test
    fun `a property in the class body that reads a contextual value only loses its own default`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Computed(Money("1250", "EUR")), "Computed"))
    }

    @Test
    fun `a check of one contextual value keeps the defaults beside another one`() {
        val sum = CheckedSum(Money("1250", "EUR"), listOf(Priced(Money("1250", "EUR"))))

        assertEquals(parse("""{"priority":1}"""), defaults(sum, "Priced"))
    }

    @Test
    fun `a contextual value in a value class or without an entry in the module leaves out the other defaults`() {
        assertEquals(parse("{}"), defaults(Wrapped(Price(Money("1250", "EUR"))), "Wrapped"))
        assertEquals(parse("{}"), defaults(Rated(Rate("1250")), "Rated"))
    }

    @Test
    fun `a default that reads a contextual value only beside some value of another default is left out`() {
        val total = Money("1250", "EUR")

        assertEquals(parse("""{"priority":1,"region":"eu"}"""), defaults(Regional(total, region = "us"), "Regional"))
        assertEquals(parse("""{"priority":1,"region":"us"}"""), defaults(Domestic(total, region = "eu"), "Domestic"))
        assertEquals(parse("""{"priority":1,"region":"us"}"""), defaults(Domestic(total, region = "eu", decimals = 3), "Domestic"))
    }

    @Test
    fun `a default that reads a contextual value only under a condition on another property is left out`() {
        val shipped = Shipped(Money("1250", "EUR"), express = false, insured = false, Delivery.PICKUP, listOf("door"))

        assertEquals(parse("""{"priority":1,"fragile":false}"""), defaults(shipped, "Shipped"))
    }

    @Test
    fun `a default that reads a contextual value under a condition met only by a late change of a number or a size is left out`() {
        val total = Money("1250", "EUR")
        val rates = mapOf(Delivery.PICKUP to 1, Delivery.LOCAL to 2)

        assertEquals(parse("""{"count":7}"""), defaults(Numbered(total, count = 5), "Numbered"))
        assertEquals(parse("""{"priority":1}"""), defaults(Lined(total, listOf(1, 2, 3)), "Lined"))
        assertEquals(parse("""{"priority":1}"""), defaults(Tariffed(total, rates), "Tariffed"))
    }

    @Test
    fun `a default that reads a contextual value only when a list is not sorted is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Sorted(Money("1250", "EUR"), listOf(1, 2, 3)), "Sorted"))
    }

    @Test
    fun `a default that reads a contextual value only when a list repeats an item is left out`() {
        val items = listOf(Article("pen", 2), Article("ink", 5))

        assertEquals(parse("""{"priority":1}"""), defaults(Repeated(Money("1250", "EUR"), items), "Repeated"))
    }

    @Test
    fun `a default that reads a contextual value under a condition that only one of two objects accepts is left out`() {
        val light = Parcel(Money("1250", "EUR"), Delivery.PICKUP, heavy = false)
        val heavy = Parcel(Money("990", "USD"), Delivery.PICKUP, heavy = true)

        assertEquals(parse("""{"priority":1}"""), defaults(Shipment(listOf(light, heavy)), "Parcel"))
    }

    @Test
    fun `a default that reads a contextual value only beside two values that the example has together is left out`() {
        val routed = Routed(Money("1250", "EUR"), region = "eu", zone = "b", decimals = 3)

        assertEquals(parse("""{"priority":1,"region":"us","zone":"a"}"""), defaults(routed, "Routed"))
    }

    @Test
    fun `a default that reads a contextual value only beside a number that its serializer corrects is left out`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Packed(Money("1250", "EUR"), count = 5), "Packed"))
    }

    @Test
    fun `a default that reads a contextual value is left out in a list that skips the items it cannot decode`() {
        val hamper = Hamper(listOf(Tallied(Money("1250", "EUR"))))

        assertEquals(parse("{}"), defaults(hamper, "Tallied"))
    }

    @Test
    fun `a default that reads another contextual value when two are equal is left out`() {
        val charging = Charging(Money("1250", "EUR"), Money("12.50", "USD"), Count(0))

        assertEquals(parse("""{"priority":1}"""), defaults(charging, "Charging"))
    }

    @Test
    fun `a default that reads a contextual value only when two equal ones meet another condition is left out`() {
        val total = Money("1250", "EUR")

        assertEquals(parse("""{"priority":1}"""), defaults(Waived(total, total, express = false), "Waived"))
        assertEquals(parse("""{"express":false,"priority":1}"""), defaults(Surcharged(total, total, express = true), "Surcharged"))
    }

    @Test
    fun `a default that reads a contextual value when two are equal is left out although another object rejects equal ones`() {
        val lenient = Settled(Money("1250", "EUR"), Money("990", "USD"), strict = false)
        val strict = Settled(Money("990", "USD"), Money("1250", "EUR"), strict = true)

        assertEquals(parse("""{"priority":1}"""), defaults(Ledger(listOf(lenient, strict)), "Settled"))
    }

    @Test
    fun `a default that reads a contextual value is left out in a list that skips items beside a place that rejects them`() {
        val main = Rushed(Money("1250", "EUR"), rush = false, level = 1)
        val item = Rushed(Money("1250", "EUR"), rush = true, level = 7)

        assertEquals(parse("{}"), defaults(Crate(main, listOf(item)), "Rushed"))
    }

    @Test
    fun `a default that reads a contextual value is left out in a list that skips items but may not be empty`() {
        val kept = Rushed(Money("1250", "EUR"), rush = false, level = 1)
        val skipped = Rushed(Money("1250", "EUR"), rush = true, level = 7)

        assertEquals(parse("{}"), defaults(Manifest(listOf(kept, skipped)), "Rushed"))
    }

    @Test
    fun `a default that needs the text of another one keeps the unrelated default`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Printed(Money("1250", "EUR")), "Printed"))
    }

    @Test
    fun `a serializer that renders its own class while that is probed does not go on without end`() {
        val example = Priced(Money("10.50", "EUR"))
        lateinit var renderer: KotlinxApiRenderer
        var depth = 0
        var deepest = 0
        val reading =
            object : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { text ->
                depth++
                deepest = maxOf(deepest, depth)
                // Stops the test itself, should the renderer not stop.
                if (depth < 10) renderer.toSchema(example, null, null)
                depth--
                money(text, "[A-Z]{3}")
            }) {}
        renderer = renderer(reading)

        assertEquals(parse("""{"priority":1}"""), defaults(example, "Priced", renderer))
        // Only the outer render reads the defaults.
        assertEquals(1, deepest)
    }

    @Test
    fun `serializers of two classes that render each other while probed do not go on without end`() {
        val example = Priced(Money("10.50", "EUR"))
        val other = Derived(Money("10.50", "EUR"))
        lateinit var renderer: KotlinxApiRenderer
        var depth = 0
        var deepest = 0
        val reading =
            object : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { text ->
                depth++
                deepest = maxOf(deepest, depth)
                // Stops the test itself, should the renderer not stop.
                if (deepest <= 2) listOf(example, other).forEach { renderer.toSchema(it, null, null) }
                depth--
                money(text, "[A-Z]{3}")
            }) {}
        renderer = renderer(reading)

        assertEquals(parse("""{"priority":1}"""), defaults(example, "Priced", renderer))
        // The outer render reads one class and the render inside it the other.
        assertEquals(2, deepest)
    }

    @Test
    fun `defaults are read by the next render after an error ended the first one`() {
        val example = Priced(Money("10.50", "EUR"))
        var broken = true
        val failing =
            object : TextSerializer<Money>("probe.Money", { "${it.amount} ${it.currency}" }, { text ->
                if (broken) throw LinkageError("incompatible")
                money(text, "[A-Z]{3}")
            }) {}
        val renderer = renderer(failing)

        assertFailsWith<LinkageError> { renderer.toSchema(example, null, null) }
        broken = false

        assertEquals(parse("""{"priority":1}"""), defaults(example, "Priced", renderer))
    }

    private fun format(money: KSerializer<Money>): ConfigurableKotlinxSerialization =
        ConfigurableKotlinxSerialization(
            json = {
                serializersModule =
                    SerializersModule {
                        contextual(Money::class, money)
                        contextual(LocalDate::class, DateText)
                        contextual(LocalTime::class, TimeText)
                        contextual(Instant::class, InstantText)
                        contextual(OffsetDateTime::class, ZonedText)
                        contextual(UUID::class, IdText)
                        contextual(Count::class, CountNumber)
                        contextual(Flag::class, FlagBoolean)
                    }
            },
        )

    private fun overrides(money: String): SchemaOverrides.Builder =
        SchemaOverrides
            .Builder()
            .type(Money::class.java, schema(money))
            .type(LocalDate::class.java, schema("string"))
            .type(LocalTime::class.java, schema("string"))
            .type(Instant::class.java, schema("string"))
            .type(OffsetDateTime::class.java, schema("string"))
            .type(UUID::class.java, schema("string"))
            .type(Count::class.java, schema("integer"))
            .type(Flag::class.java, schema("boolean"))
            .type(Rate::class.java, schema("string"))

    private fun renderer(
        money: KSerializer<Money> = AnyCurrency,
        schema: String = "string",
    ): KotlinxApiRenderer = KotlinxApiRenderer(format(money), SchemaLimits(), overrides(schema).build())

    private fun schema(type: String): JsonObject = JsonObject(mapOf("type" to JsonPrimitive(type)))

    /** The defaults in the schema called [type] of a document with [example], by property. */
    private fun defaults(
        example: Any,
        type: String,
        renderer: KotlinxApiRenderer = renderer(),
    ): JsonElement {
        val properties =
            JsonSchemaAccess
                .definitions(renderer.toSchema(example, null, null))
                .getValue(type)
                .jsonObject
                .getValue("properties")
                .jsonObject
        return JsonObject(properties.filterValues { "default" in it.jsonObject }.mapValues { it.value.jsonObject.getValue("default") })
    }

    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)

    private companion object {
        fun money(
            text: String,
            currencies: String,
        ): Money {
            val (amount, currency) = text.split(' ')
            require(amount.matches(Regex("-?\\d+(\\.\\d+)?")) && currency.matches(Regex(currencies))) { "not money" }
            return Money(amount, currency)
        }
    }
}
