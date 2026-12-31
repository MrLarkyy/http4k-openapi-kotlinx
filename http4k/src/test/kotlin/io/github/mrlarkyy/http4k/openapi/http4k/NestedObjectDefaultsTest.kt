package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.modules.PolymorphicModuleBuilder
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.http4k.format.ConfigurableKotlinxSerialization
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/**
 * Examples in which objects of one class are nested in each other up to a depth of three, in each place that can hold one
 * and in pairs of these, with one object, at each level in turn, whose given values contradict the defaults that the
 * others show.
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
        val schema = KotlinxApiRenderer(format).toSchema(example, null, null)
        val properties =
            JsonSchemaAccess
                .definitions(schema)
                .getValue("Office")
                .jsonObject
                .getValue("properties")
                .jsonObject
        return JsonObject(properties.filterValues { "default" in it.jsonObject }.mapValues { it.value.jsonObject.getValue("default") })
    }
}
