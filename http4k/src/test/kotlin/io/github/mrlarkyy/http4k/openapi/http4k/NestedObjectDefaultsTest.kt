package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.modules.PolymorphicModuleBuilder
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.format.ConfigurableKotlinxSerialization
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/**
 * Examples in which objects of one class are nested in each other up to a depth of three, in each place that can hold one
 * and in pairs of these, with one object, at each level in turn, whose given values contradict the defaults that the
 * others show. In some of them a serializer, a set or a property that is not encoded hides that object.
 */
class NestedObjectDefaultsTest {
    @Serializable
    data class Tax(
        val percent: Int,
    )

    @Serializable
    sealed interface Site

    @Serializable
    @SerialName("Depot")
    data class Depot(
        val code: Int,
    ) : Site

    @Serializable
    @SerialName("Office")
    data class Office(
        val country: String = "US",
        val business: Boolean = false,
        val content: Content? = if (country == "CZ" && business) Planned(2030) else null,
        val hasContent: Boolean = content != null,
        val rate: Int = if (country == "CZ" && business) 0 else 21,
        val tax: Tax = Tax(if (country == "CZ") 21 else 0),
    ) : Site

    /** Open, so that a contract knows only the places of one example and the made-up values stay few. */
    interface Content

    @Serializable
    @SerialName("Planned")
    data class Planned(
        val year: Int,
    ) : Content

    @Serializable
    @SerialName("Direct")
    data class Direct(
        val office: Office,
    ) : Content

    @Serializable
    @SerialName("Nullable")
    data class Nullable(
        val office: Office?,
    ) : Content

    @Serializable
    @SerialName("Listed")
    data class Listed(
        val offices: List<Office>,
    ) : Content

    @Serializable
    @SerialName("Distinct")
    data class Distinct(
        val offices: Set<Office>,
    ) : Content

    @Serializable
    @SerialName("Mapped")
    data class Mapped(
        val offices: Map<String, Office>,
    ) : Content

    @Serializable
    @SerialName("Sited")
    data class Sited(
        val site: Site,
    ) : Content

    @JvmInline
    @Serializable
    value class Box(
        val office: Office,
    )

    @Serializable
    @SerialName("Boxed")
    data class Boxed(
        val box: Box,
    ) : Content

    private enum class Place(
        val register: PolymorphicModuleBuilder<Content>.() -> Unit,
        val around: (Office) -> Content,
    ) {
        OBJECT({ subclass(Direct::class) }, ::Direct),
        NULLABLE({ subclass(Nullable::class) }, ::Nullable),
        LIST({ subclass(Listed::class) }, { Listed(listOf(Office(), it)) }),
        SET({ subclass(Distinct::class) }, { Distinct(linkedSetOf(Office(), it)) }),
        MAP({ subclass(Mapped::class) }, { Mapped(mapOf("first" to Office(), "second" to it)) }),
        SUBCLASS({ subclass(Sited::class) }, ::Sited),
        VALUE_CLASS({ subclass(Boxed::class) }, { Boxed(Box(it)) }),
    }

    /** An object whose [rate] is derived from the others, and which is rejected with some of their values. */
    interface Shop {
        val country: String
        val zone: String
        val mode: String
        val n: Int
        val rate: Int
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Shop")
    data class WrittenShop(
        override val zone: String,
        override val mode: String,
        override val n: Int,
        @EncodeDefault(EncodeDefault.Mode.ALWAYS)
        override val country: String = "US",
        val id: Long = 0,
        val content: Content? = null,
        override val rate: Int = rateOf(country, zone, mode, n),
        val open: Boolean = true,
    ) : Shop {
        init {
            check(this)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Shop")
    data class HiddenShop(
        override val zone: String,
        override val mode: String,
        override val n: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        override val country: String = "US",
        val id: Long = 0,
        val content: Content? = null,
        override val rate: Int = rateOf(country, zone, mode, n),
        val open: Boolean = true,
    ) : Shop {
        init {
            check(this)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Shop")
    data class WrittenKeyedShop(
        override val zone: String,
        override val mode: String,
        override val n: Int,
        @EncodeDefault(EncodeDefault.Mode.ALWAYS)
        override val country: String = "US",
        val id: Long = 0,
        val content: Content? = null,
        override val rate: Int = rateOf(country, zone, mode, n),
        val open: Boolean = true,
    ) : Shop {
        init {
            check(this)
        }

        override fun equals(other: Any?): Boolean = other is WrittenKeyedShop && other.id == id

        override fun hashCode(): Int = id.hashCode()
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("Shop")
    data class HiddenKeyedShop(
        override val zone: String,
        override val mode: String,
        override val n: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        override val country: String = "US",
        val id: Long = 0,
        val content: Content? = null,
        override val rate: Int = rateOf(country, zone, mode, n),
        val open: Boolean = true,
    ) : Shop {
        init {
            check(this)
        }

        override fun equals(other: Any?): Boolean = other is HiddenKeyedShop && other.id == id

        override fun hashCode(): Int = id.hashCode()
    }

    /** Only the shops that are equal by their id have one; it would tell a replacement from the others. */
    @Suppress("UNCHECKED_CAST")
    private enum class ShopKind(
        serializer: KSerializer<out Shop>,
        val constant: String,
        val create: (like: Likeness, id: Long, content: Content?) -> Shop,
    ) {
        WRITTEN(
            WrittenShop.serializer(),
            WRITTEN_CONSTANT,
            { like, _, content -> WrittenShop(like.zone, like.mode, NUMBER, like.country, content = content, rate = like.rate) },
        ),
        HIDDEN(
            HiddenShop.serializer(),
            HIDDEN_CONSTANT,
            { like, _, content -> HiddenShop(like.zone, like.mode, NUMBER, like.country, content = content, rate = like.rate) },
        ),
        WRITTEN_BY_ID(
            WrittenKeyedShop.serializer(),
            WRITTEN_CONSTANT,
            { like, id, content -> WrittenKeyedShop(like.zone, like.mode, NUMBER, like.country, id, content, like.rate) },
        ),
        HIDDEN_BY_ID(
            HiddenKeyedShop.serializer(),
            HIDDEN_CONSTANT,
            { like, id, content -> HiddenKeyedShop(like.zone, like.mode, NUMBER, like.country, id, content, like.rate) },
        ),
        ;

        val serializer = serializer as KSerializer<Shop>
    }

    class SkippingList<T>(
        item: KSerializer<T>,
    ) : DefaultValuesTest.LenientListSerializer<T>(item, emptyList())

    /** Puts an object in place of a rejected one that has all of its values but the country. */
    class ReplacingList<T>(
        item: KSerializer<T>,
    ) : DefaultValuesTest.LenientListSerializer<T>(
            item,
            listOf(Json.decodeFromString(item, """{"zone":"US","mode":"any","n":$NUMBER}""")),
        )

    class SkippingSet<T>(
        item: KSerializer<T>,
    ) : KSerializer<Set<T>> {
        private val items = SkippingList(item)
        override val descriptor: SerialDescriptor = SetSerializer(item).descriptor

        override fun serialize(
            encoder: Encoder,
            value: Set<T>,
        ) = items.serialize(encoder, value.toList())

        override fun deserialize(decoder: Decoder): Set<T> = items.deserialize(decoder).toSet()
    }

    @Serializable
    @SerialName("Single")
    data class Single<T>(
        val shop: T,
    ) : Content

    @Serializable
    @SerialName("Row")
    data class Row<T>(
        val shops: List<T>,
    ) : Content

    @Serializable
    @SerialName("Group")
    data class Group<T>(
        val shops: Set<T>,
    ) : Content

    @Serializable
    @SerialName("Named")
    data class Named<T>(
        val shops: Map<String, T>,
    ) : Content

    @Serializable
    @SerialName("Skipping")
    data class Skipping<T>(
        @Serializable(with = SkippingList::class)
        val shops: List<T>,
    ) : Content

    @Serializable
    @SerialName("Replacing")
    data class Replacing<T>(
        @Serializable(with = ReplacingList::class)
        val shops: List<T>,
    ) : Content

    @Serializable
    @SerialName("SkippingGroup")
    data class SkippingGroup<T>(
        @Serializable(with = SkippingSet::class)
        val shops: Set<T>,
    ) : Content

    private enum class ShopPlace(
        val register: PolymorphicModuleBuilder<Content>.(KSerializer<Shop>) -> Unit,
        val around: (List<Shop>) -> Content,
    ) {
        OBJECT({ subclass(Single.serializer(it)) }, { Single(it[1]) }),
        LIST({ subclass(Row.serializer(it)) }, { Row(it) }),
        SET({ subclass(Group.serializer(it)) }, { Group(it.toSet()) }),
        MAP({ subclass(Named.serializer(it)) }, { Named(it.withIndex().associate { (at, shop) -> "shop$at" to shop }) }),
        SKIPPING_LIST({ subclass(Skipping.serializer(it)) }, { Skipping(it) }),
        REPLACING_LIST({ subclass(Replacing.serializer(it)) }, { Replacing(it) }),
        SKIPPING_SET({ subclass(SkippingGroup.serializer(it)) }, { SkippingGroup(it.toSet()) }),
    }

    /** What a shop of an example is like. */
    private enum class Likeness(
        val country: String,
        val zone: String,
        val rate: Int,
        val mode: String = "any",
    ) {
        ORDINARY("US", "US", 7),

        /** Its country is not the default one but changes nothing. */
        ABROAD("SK", "US", 7),

        /** Its country gives it another rate. */
        CONTRADICTING("CZ", "US", 9),

        /** Without its rate it is rejected. */
        REJECTED("DE", "US", 3),

        /** Another number gives it another rate. */
        CONTRADICTING_LATER("US", "CZ", 7),

        /** With another number it is rejected. */
        REJECTED_LATER("US", "DE", 7),

        /** Only its zone and its mode together give it another rate with another number. */
        COMBINING("US", "PL", 7, "food"),
        WITH_ITS_ZONE("US", "PL", 7),
        WITH_ITS_MODE("US", "US", 7, "food"),
    }

    /**
     * What the differing object of an example is like, one [next] to it in a collection, those [around] it and inside it,
     * and the one [beside] each of these.
     */
    private enum class Difference(
        val like: Likeness,
        val next: Likeness? = null,
        val around: Likeness = Likeness.ORDINARY,
        val beside: Likeness = Likeness.ABROAD,
    ) {
        CONTRADICTS(Likeness.CONTRADICTING),
        IS_REJECTED(Likeness.REJECTED),
        CONTRADICTS_NEXT_TO_REJECTED(Likeness.CONTRADICTING_LATER, next = Likeness.REJECTED_LATER),
        COMBINES_THE_OTHERS(Likeness.COMBINING, around = Likeness.WITH_ITS_ZONE, beside = Likeness.WITH_ITS_MODE),
    }

    private companion object {
        const val WRITTEN_CONSTANT = """{"country":"US","id":0,"content":null,"open":true}"""
        const val HIDDEN_CONSTANT = """{"id":0,"content":null,"open":true}"""
        const val NUMBER = 5
        val DERIVING = setOf("CZ", "DE")

        fun rateOf(
            country: String,
            zone: String,
            mode: String,
            n: Int,
        ): Int = if (country in DERIVING || (n == 0 && (zone in DERIVING || (zone == "PL" && mode == "food")))) 9 else 7

        fun check(shop: Shop) = require(shop.rate < 5 || (shop.country != "DE" && (shop.zone != "DE" || shop.n != 0)))
    }

    @TestFactory
    fun `a derived default is not published whatever hides its object`(): List<DynamicTest> =
        ShopKind.entries.flatMap { kind ->
            shopShapes(kind).flatMap { places ->
                Difference.entries.map { difference ->
                    dynamicTest("$kind: ${places.joinToString(" / ")} $difference") {
                        val levels = places.size - 1..places.size
                        val shown = levels.associateWith { shopDefaults(kind, places, it, difference) }

                        assertEquals(levels.associateWith { null }, levels.associateWith { shown.getValue(it)["rate"] })
                        if (difference == Difference.CONTRADICTS || difference == Difference.COMBINES_THE_OTHERS) {
                            val constant = Json.parseToJsonElement(kind.constant)
                            assertEquals(levels.associateWith { constant }, shown)
                        }
                    }
                }
            }
        }

    /** Each place alone, and every other one around one that is another for each [kind], as all pairs would take too long. */
    private fun shopShapes(kind: ShopKind): List<List<ShopPlace>> {
        val places = ShopPlace.entries
        val outer = places.filterIndexed { at, _ -> at % 2 == kind.ordinal % 2 }
        return places.map { listOf(it) } + outer.map { listOf(it, places[(it.ordinal + kind.ordinal + 1) % places.size]) }
    }

    private fun shopDefaults(
        kind: ShopKind,
        places: List<ShopPlace>,
        differing: Int,
        difference: Difference,
    ): JsonObject {
        fun at(depth: Int): Shop {
            val id = depth * 10L
            val content =
                places.getOrNull(depth)?.let { place ->
                    val next = difference.next?.takeIf { depth + 1 == differing }?.let { kind.create(it, id + 2, null) }
                    place.around(listOfNotNull(kind.create(difference.beside, id + 1, null), at(depth + 1), next))
                }
            return kind.create(if (depth == differing) difference.like else difference.around, id, content)
        }

        val format =
            ConfigurableKotlinxSerialization({
                serializersModule =
                    SerializersModule {
                        polymorphic(Content::class) { places.distinct().forEach { it.register(this, kind.serializer) } }
                    }
            })
        return defaultsOf("Shop", KotlinxApiRenderer(format).toSchema(at(0), null, null))
    }

    @TestFactory
    fun `only the constant defaults are kept whichever of the nested objects contradicts the others`(): List<DynamicTest> {
        val constant = Json.parseToJsonElement("""{"country":"US","business":false}""")

        return shapes().map { places ->
            dynamicTest(places.joinToString(" / ").ifEmpty { "alone" }) {
                val levels = 0..places.size

                assertEquals(levels.associateWith { constant }, levels.associateWith { defaults(example(places, it), places) })
            }
        }
    }

    /**
     * No place, each one alone, and each one inside and around each other one, the outermost first. Three different places
     * in one example make this test take minutes.
     */
    private fun shapes(): List<List<Place>> =
        listOf(emptyList<Place>()) +
            Place.entries.map { listOf(it) } +
            Place.entries.flatMap { outer -> Place.entries.map { listOf(outer, it, outer) } }

    /** Offices nested in each other at [places], of which the one at the level [differing] has other given values. */
    private fun example(
        places: List<Place>,
        differing: Int,
    ): Office {
        fun at(depth: Int): Office {
            val office = if (depth == differing) Office("CZ", business = true) else Office()
            val content = places.getOrNull(depth)?.around?.invoke(at(depth + 1))
            return office.copy(content = content, hasContent = content != null)
        }
        return at(0)
    }

    private fun defaults(
        example: Office,
        places: List<Place>,
    ): JsonElement {
        val format =
            ConfigurableKotlinxSerialization({
                serializersModule =
                    SerializersModule {
                        polymorphic(Content::class) {
                            subclass(Planned::class)
                            places.distinct().forEach { it.register(this) }
                        }
                    }
            })
        return defaultsOf("Office", KotlinxApiRenderer(format).toSchema(example, null, null))
    }

    private fun defaultsOf(
        type: String,
        schema: JsonSchema<JsonElement>,
    ): JsonObject {
        val properties =
            JsonSchemaAccess
                .definitions(schema)
                .getValue(type)
                .jsonObject
                .getValue("properties")
                .jsonObject
        return JsonObject(properties.filterValues { "default" in it.jsonObject }.mapValues { it.value.jsonObject.getValue("default") })
    }
}
