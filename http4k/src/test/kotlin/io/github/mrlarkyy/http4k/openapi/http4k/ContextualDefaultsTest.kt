package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Defaults of classes that have a required value of a contextual serializer, which is changed as its JSON scalar. */
class ContextualDefaultsTest {
    data class Money(
        val amount: String,
        val currency: String,
    )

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

    @Test
    fun `a default beside a required contextual text is written`() {
        assertEquals(parse("""{"priority":1}"""), defaults(Priced(Money("1250", "EUR")), "Priced"))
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

    private fun format(money: KSerializer<Money>): ConfigurableKotlinxSerialization =
        ConfigurableKotlinxSerialization(
            json = {
                serializersModule =
                    SerializersModule {
                        contextual(Money::class, money)
                        contextual(LocalDate::class, DateText)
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
            .type(Instant::class.java, schema("string"))
            .type(OffsetDateTime::class.java, schema("string"))
            .type(UUID::class.java, schema("string"))
            .type(Count::class.java, schema("integer"))
            .type(Flag::class.java, schema("boolean"))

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
