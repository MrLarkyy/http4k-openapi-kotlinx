package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import io.github.mrlarkyy.http4k.openapi.tests.golden.GenericSealedContract.Envelope
import io.github.mrlarkyy.http4k.openapi.tests.golden.GenericSealedContract.Ok
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization

/**
 * One route per way in which the default of a property can hold [HIDDEN], the default of a property that
 * [withoutHiddenDefaults] leaves out. The examples hold other values, so only a default can show it.
 */
object OmittedDefaultsContract {
    const val HIDDEN = "hidden-region"
    private const val SHOWN = "shown-region"

    @Serializable
    sealed interface Located

    @Serializable
    @SerialName("omitted.Item")
    data class Item(
        val region: String = HIDDEN,
    ) : Located

    @Serializable
    @SerialName("omitted.Shelf")
    data class Shelf(
        val item: Item,
    ) : Located

    interface Place

    @Serializable
    @SerialName("omitted.Shop")
    data class Shop(
        val item: Item,
    ) : Place

    @Serializable
    @SerialName("omitted.Renamed")
    data class Renamed(
        @SerialName("region-code") val region: String = HIDDEN,
    )

    @Serializable
    @SerialName("omitted.Secret")
    @JvmInline
    value class Secret(
        val region: String = HIDDEN,
    )

    @Serializable
    @SerialName("omitted.Wrapped")
    @JvmInline
    value class Wrapped(
        val item: Item,
    )

    @Serializable
    data class Box<T>(
        val content: T,
    )

    @Serializable
    data class Tree(
        val item: Item,
        val children: List<Tree>,
    )

    @Serializable
    @SerialName("omitted.Parcel")
    data class Parcel(
        val item: Item,
    )

    @Serializable
    @SerialName("omitted.Anything")
    data class Anything(
        val item: Item,
    )

    /** Its serializer writes a property that its descriptor does not have. */
    @Serializable(with = CrateSerializer::class)
    data class Crate(
        val label: String,
        val item: Item,
    )

    object CrateSerializer : KSerializer<Crate> {
        override val descriptor = buildClassSerialDescriptor("omitted.Crate") { element<String>("label") }

        override fun serialize(
            encoder: Encoder,
            value: Crate,
        ) {
            val json = encoder as JsonEncoder
            json.encodeJsonElement(
                buildJsonObject {
                    put("label", value.label)
                    put("item", json.json.encodeToJsonElement(Item.serializer(), value.item))
                },
            )
        }

        override fun deserialize(decoder: Decoder): Crate {
            val json = decoder as JsonDecoder
            val crate = json.decodeJsonElement().jsonObject
            val item = json.json.decodeFromJsonElement(Item.serializer(), crate.getValue("item"))
            return Crate(crate.getValue("label").jsonPrimitive.content, item)
        }
    }

    @Serializable
    data class InObject(
        val held: Item = Item(),
    )

    @Serializable
    data class InGenericArgument(
        val held: Box<Item> = Box(Item()),
    )

    @Serializable
    data class InDroppedArgument(
        val held: Envelope<Item> = Envelope(Ok(Item())),
    )

    @Serializable
    data class InDroppedScalarArgument(
        val held: Envelope<Secret> = Envelope(Ok(Secret())),
    )

    @Serializable
    data class InList(
        val held: List<Item> = listOf(Item()),
    )

    @Serializable
    data class InMapValue(
        val held: Map<String, Item> = mapOf("a" to Item()),
    )

    @Serializable
    data class InMapKey(
        val held: Map<Secret, Int> = mapOf(Secret() to 1),
    )

    @Serializable
    data class InNullable(
        val held: Item? = Item(),
    )

    @Serializable
    data class InValueClass(
        val held: Wrapped = Wrapped(Item()),
    )

    @Serializable
    data class OfValueClass(
        val held: Secret = Secret(),
    )

    @Serializable
    data class AsSealedSubtype(
        val held: Located = Item(),
    )

    @Serializable
    data class InSealedSubtype(
        val held: Located = Shelf(Item()),
    )

    @Serializable
    data class InOpenSubtype(
        val held: Place = Shop(Item()),
    )

    @Serializable
    data class InRecursion(
        val held: Tree = Tree(Item(SHOWN), listOf(Tree(Item(), emptyList()))),
    )

    @Serializable
    data class WithRenamedKey(
        val held: Renamed = Renamed(),
    )

    @Serializable
    data class InOverriddenType(
        val held: Parcel = Parcel(Item()),
    )

    @Serializable
    data class InTypeOfAnyJson(
        val held: Anything = Anything(Item()),
    )

    @Serializable
    data class InContextual(
        @Contextual val held: Secret = Secret(),
    )

    @Serializable
    data class InUndeclaredProperty(
        val held: Crate = Crate("a", Item()),
    )

    /** Knows the open subtype and the contextual serializer. */
    object Format : ConfigurableKotlinxSerialization({
        serializersModule =
            SerializersModule {
                polymorphic(Place::class) { subclass(Shop::class) }
                contextual(Secret::class, Secret.serializer())
            }
    })

    /** The routes by the class whose property `held` has the default. */
    fun routes(): Map<String, ContractRoute> {
        val item = Item(SHOWN)
        val secret = Secret(SHOWN)
        return mapOf(
            route(InObject(item)),
            route(InGenericArgument(Box(item))),
            route(InDroppedArgument(Envelope(Ok(item)))),
            route(InDroppedScalarArgument(Envelope(Ok(secret)))),
            route(InList(listOf(item))),
            route(InMapValue(mapOf("a" to item))),
            route(InMapKey(mapOf(secret to 1))),
            route(InNullable(item)),
            route(InValueClass(Wrapped(item))),
            route(OfValueClass(secret)),
            route(AsSealedSubtype(item)),
            route(InSealedSubtype(Shelf(item))),
            route(InOpenSubtype(Shop(item))),
            route(InRecursion(Tree(item, emptyList()))),
            route(WithRenamedKey(Renamed(SHOWN))),
            route(InOverriddenType(Parcel(item))),
            route(InTypeOfAnyJson(Anything(item))),
            route(InContextual(secret)),
            route(InUndeclaredProperty(Crate("a", item))),
        )
    }

    /** The schemas that the contextual and the overridden types need. */
    fun schemas(): SchemaOverrides.Builder =
        SchemaOverrides
            .Builder()
            .serialName("omitted.Parcel", buildJsonObject { put("type", "object") })
            .serialName("omitted.Anything", buildJsonObject {})
            .type(Secret::class.java, buildJsonObject { put("type", "string") })

    /** [schemas] that leave out every default that is [HIDDEN]. */
    fun withoutHiddenDefaults(): SchemaOverrides =
        schemas()
            .withoutDefault("omitted.Item", "region")
            .withoutDefault("omitted.Secret", "region")
            .withoutDefault("omitted.Renamed", "region-code")
            .build()

    private inline fun <reified T : Any> route(example: T): Pair<String, ContractRoute> {
        val name = checkNotNull(T::class.simpleName)
        val lens = with(Format) { Body.auto<T>().toLens() }
        val route =
            "/$name" meta {
                description = "Returns one $name."
                returning(OK, lens to example)
            } bindContract GET to { _: Request -> Response(OK) }
        return name to route
    }
}
