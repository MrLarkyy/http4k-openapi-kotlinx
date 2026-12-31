package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Other JSON values for an encoded value, to tell whether a default is read from it. Lists and maps change their size
 * and their first and last entries, objects their properties, polymorphic values their subclass, and a null or an empty
 * collection gets a value.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ExampleVariants(
    private val maxDepth: Int,
    private val polymorphic: PolymorphicDescriptors,
) {
    /**
     * Replacements for [value] of [descriptor], none when there is no other value to offer. The first changes as much as
     * possible, the others are smaller steps for a constructor that rejects it.
     */
    fun of(
        descriptor: SerialDescriptor,
        value: JsonElement,
        depth: Int = 0,
    ): List<JsonElement> {
        if (depth >= maxDepth) return emptyList()
        val type = descriptor.nonNullOriginal
        if (value is JsonNull) return listOfNotNull(sample(type, 0))
        return when {
            type.kind == StructureKind.LIST && value is JsonArray -> ofList(type, value, depth)
            type.kind == StructureKind.MAP && value is JsonObject -> ofMap(type, value, depth)
            type.kind is PolymorphicKind && value is JsonObject -> ofSubclass(type, value, depth)
            value is JsonObject -> ofObject(type, value, depth)
            value is JsonPrimitive -> listOfNotNull(ofPrimitive(type, value), sameShape(type, value))
            else -> emptyList()
        }
    }

    private fun ofList(
        list: SerialDescriptor,
        value: JsonArray,
        depth: Int,
    ): List<JsonElement> {
        val items = list.getElementDescriptor(0)
        if (value.isEmpty()) return listOfNotNull(sample(items.nonNullOriginal, 0)?.let { JsonArray(listOf(it)) })

        fun changed(item: JsonElement): JsonElement = of(items, item, depth + 1).firstOrNull() ?: item

        val head = changed(value.first())
        // A single item is changed once and takes a small sample as the other end: changing or repeating it for both
        // ends would double the work, or the size, with every level of nesting.
        val only = value.singleOrNull()
        val tail =
            when (only) {
                null -> changed(value.last())
                is JsonPrimitive -> head
                else -> sample(items.nonNullOriginal, 0) ?: only
            }
        return listOf(JsonArray(listOf(head) + value + tail), JsonArray(emptyList()))
    }

    private fun ofMap(
        map: SerialDescriptor,
        value: JsonObject,
        depth: Int,
    ): List<JsonElement> {
        val keys = map.getElementDescriptor(0).nonNullOriginal
        val values = map.getElementDescriptor(1)
        if (value.isEmpty()) {
            val key = sample(keys, 0) as? JsonPrimitive ?: return emptyList()
            val entry = sample(values.nonNullOriginal, 0) ?: return emptyList()
            return listOf(JsonObject(mapOf(key.content to entry)))
        }
        val grown = LinkedHashMap<String, JsonElement>(value.size * 2)
        value.forEach { (key, entry) -> grown[key] = of(values, entry, depth + 1).firstOrNull() ?: entry }
        val first = value.keys.first()
        val added = ofPrimitive(keys, JsonPrimitive(first))?.content
        // The unchanged entry: repeating the changed one would double the size with every level of nesting.
        if (added != null && added !in grown) grown[added] = value.getValue(first)
        return listOf(JsonObject(grown), JsonObject(emptyMap()))
    }

    // The discriminator is no element of the subclass, so it stays as it is.
    private fun ofSubclass(
        base: SerialDescriptor,
        value: JsonObject,
        depth: Int,
    ): List<JsonElement> {
        val subclass = polymorphic.subclassOf(base, value) ?: return emptyList()
        val other = samplePolymorphic(base, 0, except = subclass.serialName)
        return listOfNotNull(other) + ofObject(subclass, value, depth)
    }

    private fun samplePolymorphic(
        base: SerialDescriptor,
        depth: Int,
        except: String? = null,
    ): JsonObject? =
        polymorphic
            .subclasses(base)
            .filter { it.serialName != except }
            .firstNotNullOfOrNull { subclass ->
                sampleObject(subclass, depth)?.let {
                    JsonObject(it + (polymorphic.discriminator(base) to JsonPrimitive(subclass.serialName)))
                }
            }

    private fun ofObject(
        type: SerialDescriptor,
        value: JsonObject,
        depth: Int,
    ): List<JsonElement> {
        val changes = LinkedHashMap<String, JsonElement>()
        for (index in 0 until type.elementsCount) {
            val name = type.getElementName(index)
            val element = value[name] ?: continue
            of(type.getElementDescriptor(index), element, depth + 1).firstOrNull()?.let { changes[name] = it }
        }
        if (changes.isEmpty()) return emptyList()
        val all = JsonObject(value + changes)
        if (changes.size == 1) return listOf(all)
        return listOf(all) + changes.map { (name, change) -> JsonObject(value + (name to change)) }
    }

    private fun ofPrimitive(
        type: SerialDescriptor,
        value: JsonPrimitive,
    ): JsonPrimitive? =
        when (type.kind) {
            PrimitiveKind.STRING -> JsonPrimitive(value.content + "x")
            PrimitiveKind.CHAR -> JsonPrimitive(if (value.content == "x") "y" else "x")
            PrimitiveKind.BOOLEAN -> value.booleanOrNull?.let { JsonPrimitive(!it) }
            SerialKind.ENUM -> otherEntry(type, value.content)
            else -> incremented(value.content)
        }

    // Another value of the same length and kind of characters, for a constructor that checks the shape.
    private fun sameShape(
        type: SerialDescriptor,
        value: JsonPrimitive,
    ): JsonPrimitive? {
        if (type.kind == PrimitiveKind.BOOLEAN || type.kind == PrimitiveKind.CHAR || type.kind == SerialKind.ENUM) {
            return null
        }
        val rotated = String(CharArray(value.content.length) { rotate(value.content[it]) })
        return when {
            rotated == value.content -> null
            type.kind == PrimitiveKind.STRING -> JsonPrimitive(rotated)
            else -> rotated.toLongOrNull()?.let(::JsonPrimitive) ?: rotated.toDoubleOrNull()?.let(::JsonPrimitive)
        }
    }

    // Nine becomes one, so that a number gets no leading zero.
    private fun rotate(char: Char): Char =
        when (char) {
            'z' -> 'a'
            'Z' -> 'A'
            '9' -> '1'
            in 'a'..'y', in 'A'..'Y', in '0'..'8' -> char + 1
            else -> char
        }

    private fun otherEntry(
        enum: SerialDescriptor,
        current: String,
    ): JsonPrimitive? =
        (0 until enum.elementsCount)
            .map(enum::getElementName)
            .firstOrNull { it != current }
            ?.let(::JsonPrimitive)

    private fun incremented(number: String): JsonPrimitive? {
        val whole = number.toLongOrNull()
        if (whole != null) return JsonPrimitive(whole + 1)
        return number.toDoubleOrNull()?.let { JsonPrimitive(it + 1) }
    }

    /** Some value of [type] that is not null, built from its required elements only. */
    private fun sample(
        type: SerialDescriptor,
        depth: Int,
    ): JsonElement? =
        when (type.kind) {
            PrimitiveKind.STRING, PrimitiveKind.CHAR -> JsonPrimitive("x")
            PrimitiveKind.BOOLEAN -> JsonPrimitive(true)
            is PrimitiveKind -> JsonPrimitive(1)
            SerialKind.ENUM -> if (type.elementsCount == 0) null else JsonPrimitive(type.getElementName(0))
            StructureKind.LIST -> JsonArray(emptyList())
            StructureKind.MAP -> JsonObject(emptyMap())
            StructureKind.CLASS, StructureKind.OBJECT -> sampleObject(type, depth)
            is PolymorphicKind -> samplePolymorphic(type, depth)
            else -> null
        }

    private fun sampleObject(
        type: SerialDescriptor,
        depth: Int,
    ): JsonObject? {
        if (depth >= MAX_SAMPLE_DEPTH) return null
        val properties = LinkedHashMap<String, JsonElement>()
        for (index in 0 until type.elementsCount) {
            if (type.isElementOptional(index)) continue
            val element = type.getElementDescriptor(index)
            properties[type.getElementName(index)] =
                if (element.isNullable) JsonNull else sample(element, depth + 1) ?: return null
        }
        return JsonObject(properties)
    }

    private companion object {
        /** Keeps a sample small: classes that require each other would otherwise multiply. */
        const val MAX_SAMPLE_DEPTH = 4
    }
}
