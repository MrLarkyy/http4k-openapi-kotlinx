package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** `@Serializable` types for the schema tests; the schema name of each is its simple name. */
@OptIn(ExperimentalSerializationApi::class)
internal object SchemaFixtures {
    @Serializable
    data class Inner(
        val id: String,
    )

    @Serializable
    data class Item(
        val name: String,
        val count: Int,
        val big: Long,
        val price: Double,
        val ok: Boolean,
        val inner: Inner,
    )

    @Serializable
    data class Wrapper(
        val inner: Inner,
        val label: String,
    )

    @Serializable
    data object Marker

    @Serializable
    data class Tree(
        val label: String,
        val child: Tree?,
    )

    @Serializable
    data class Recursive(
        val label: String,
        val self: Recursive,
    )

    @Serializable
    data class Nullable(
        val value: String?,
    )

    @Serializable
    data class Optional(
        val value: String = "x",
    )

    @Serializable
    data class WithList(
        val values: List<String>,
    )

    @Serializable
    data class WithMap(
        val values: Map<String, String>,
    )

    @Serializable
    enum class Color {
        @SerialName("dark-red")
        RED,
        GREEN,
    }

    @Serializable
    data class Kinds(
        val byte: Byte,
        val short: Short,
        val int: Int,
        val long: Long,
        val float: Float,
        val double: Double,
        val char: Char,
        val text: String,
        val flag: Boolean,
        val color: Color,
    )

    @Serializable
    data class Forms(
        val text: String?,
        val color: Color?,
        val inner: Inner?,
    )

    @Serializable
    data class Presence(
        val plain: String,
        val defaulted: String = "x",
        val nullable: String?,
    )

    @Serializable
    data class WithJsonPrimitive(
        val value: JsonPrimitive,
    )

    @Serializable
    data class WithJsonElement(
        val value: JsonElement?,
    )

    @Serializable
    @JvmInline
    value class Id(
        val value: String,
    )

    @Serializable
    @JvmInline
    value class MaybeId(
        val value: String?,
    )

    @Serializable
    data class WithMaybe(
        val id: MaybeId,
    )

    @Serializable
    @JvmInline
    value class SelfList(
        val children: List<SelfList>,
    )

    @Serializable
    sealed interface Tagged

    @Serializable
    @JvmInline
    value class TaggedText(
        val value: String,
    ) : Tagged

    @Serializable
    data class WithValueVariant(
        val tagged: Tagged,
    )

    @Serializable
    data class WithJsonObject(
        val value: JsonObject,
    )

    @Serializable
    data class WithJsonArray(
        val value: JsonArray,
    )

    @Serializable
    data class Chain<T>(
        val value: T,
        val next: Chain<T>?,
    )

    @Serializable
    data class BinTree<T>(
        val value: T,
        val left: BinTree<T>?,
        val right: BinTree<T>?,
    )

    @Serializable
    data class Forest(
        val numbers: BinTree<Int>,
        val texts: BinTree<String>,
    )

    @Serializable
    sealed interface Shape

    @Serializable
    data class WithSealed(
        val shape: Shape,
    )

    interface Unregistered

    @Serializable
    data class WithOpen(
        val shape: Unregistered,
    )

    @Serializable
    sealed interface Clashing

    @Serializable
    data class Typed(
        val type: String,
    ) : Clashing

    @Serializable
    data class WithClash(
        val shape: Clashing,
    )

    @Serializable
    @SerialName("shop.Order Item!")
    data class Renamed(
        val value: String,
    )

    @Serializable
    @SerialName("first.Dup")
    data class DupFirst(
        val value: String,
    )

    @Serializable
    @SerialName("second.Dup")
    data class DupSecond(
        val value: String,
    )

    @Serializable
    @SerialName("Same")
    data class SameV1(
        val id: String,
    )

    @Serializable
    @SerialName("Same")
    data class SameV2(
        val key: String,
    )

    @Serializable
    data class WrapsSame(
        val first: SameV1,
        val second: SameV2,
    )

    @Serializable
    @SerialName(LONG_NAME)
    data class LongNamed(
        val value: JsonElement,
    )

    const val LONG_NAME =
        "p.0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789" +
            "0123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789" +
            "0123456789012345678901234567890123456789"

    data class NotSerializable(
        val value: String,
    )

    @Serializable
    @SerialName("Mode")
    enum class ModeA {
        A,
    }

    @Serializable
    @SerialName("Mode")
    enum class ModeB {
        B,
    }

    @Serializable
    @SerialName("Twin")
    data class TwinA(
        val mode: ModeA,
    )

    @Serializable
    @SerialName("Twin")
    data class TwinB(
        val mode: ModeB,
    )

    @Serializable
    data class Box<T>(
        val value: T,
    )

    @Serializable
    data class Both<T, U>(
        val first: Box<T>,
        val second: Box<U>,
    )

    @Serializable
    data class TwinHolder(
        val a: Both<TwinA, TwinA>,
        val b: Both<TwinA, TwinB>,
    )

    @Serializable
    data class Nest<T, U>(
        val value: T,
        val next: List<Nest<U, T>>,
    )

    @Serializable
    data class NestHolder(
        val a: Nest<TwinA, TwinA>,
        val b: Nest<TwinA, TwinB>,
    )

    @Serializable
    data class D<T>(
        val value: T,
    )

    @Serializable
    data class C<T>(
        val next: D<T>,
    )

    @Serializable
    data class B<T>(
        val next: C<T>,
    )

    @Serializable
    data class A<T>(
        val next: B<T>,
    )

    // The shallow ones come first, so the walk itself stays within the depth limit.
    @Serializable
    data class DeepRoot(
        val d: D<Int>,
        val c: C<Int>,
        val b: B<Int>,
        val a: A<Int>,
        val dText: D<String>,
        val cText: C<String>,
        val bText: B<String>,
        val aText: A<String>,
    )

    @Serializable
    @SerialName("Shape")
    @JsonClassDiscriminator("round")
    sealed interface RoundShape

    @Serializable
    @SerialName("Shape")
    @JsonClassDiscriminator("flat")
    sealed interface FlatShape

    @Serializable
    data class Leaf(
        val size: Int,
    ) : RoundShape,
        FlatShape

    @Serializable
    data class TwoShapes(
        val round: RoundShape,
        val flat: FlatShape,
    )
}
