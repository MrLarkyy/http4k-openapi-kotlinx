package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Small JSON values built from a descriptor alone, for a place where the example has none. */
@OptIn(ExperimentalSerializationApi::class)
internal class ExampleSamples(
    private val polymorphic: PolymorphicDescriptors,
    private val resolver: ElementResolver,
) {
    /**
     * Values of [element] that are not null: both of a Boolean, every entry of an enum, some of every subclass, otherwise
     * the same value with each of [TEXTS] as its strings. Empty when its required classes are nested too deeply.
     */
    fun of(element: SerialDescriptor): List<JsonElement> = groupsOf(element).flatten()

    /** The values of [of] in one group for each subclass, or in a single group when [element] is not polymorphic. */
    fun groupsOf(element: SerialDescriptor): List<List<JsonElement>> {
        val resolved = resolver.resolve(element)
        if (resolved.override != null) return emptyList()
        val type = resolved.descriptor
        return when (type.kind) {
            PrimitiveKind.BOOLEAN -> {
                listOf(listOf(JsonPrimitive(true), JsonPrimitive(false)))
            }

            SerialKind.ENUM -> {
                listOf(List(type.elementsCount) { JsonPrimitive(type.getElementName(it)) })
            }

            is PolymorphicKind -> {
                polymorphic.subclasses(type).map { subclass ->
                    TEXTS.mapNotNull { subclassSample(type, subclass, it, 0) }.distinct()
                }
            }

            else -> {
                listOf(TEXTS.mapNotNull { sample(type, it, 0) }.distinct())
            }
        }
    }

    private fun sample(
        element: SerialDescriptor,
        text: String,
        depth: Int,
    ): JsonElement? {
        val resolved = resolver.resolve(element)
        if (resolved.override != null) return null
        val type = resolved.descriptor
        return when (type.kind) {
            PrimitiveKind.STRING -> JsonPrimitive(text)
            PrimitiveKind.CHAR -> JsonPrimitive("x")
            PrimitiveKind.BOOLEAN -> JsonPrimitive(true)
            is PrimitiveKind -> JsonPrimitive(1)
            SerialKind.ENUM -> if (type.elementsCount == 0) null else JsonPrimitive(type.getElementName(0))
            StructureKind.LIST -> listSample(type, text, depth)
            StructureKind.MAP -> mapSample(type, text, depth)
            StructureKind.CLASS, StructureKind.OBJECT -> objectSample(type, text, depth)
            is PolymorphicKind -> polymorphic.subclasses(type).firstNotNullOfOrNull { subclassSample(type, it, text, depth) }
            else -> null
        }
    }

    // Only a collection that is asked for has an item: those inside a sample are empty, which keeps it small.
    private fun listSample(
        list: SerialDescriptor,
        text: String,
        depth: Int,
    ): JsonArray? {
        if (depth > 0) return JsonArray(emptyList())
        return sample(list.getElementDescriptor(0), text, 1)?.let { JsonArray(listOf(it)) }
    }

    private fun mapSample(
        map: SerialDescriptor,
        text: String,
        depth: Int,
    ): JsonObject? {
        if (depth > 0) return JsonObject(emptyMap())
        val key = sample(map.getElementDescriptor(0), text, 1) as? JsonPrimitive ?: return null
        val value = sample(map.getElementDescriptor(1), text, 1) ?: return null
        return JsonObject(mapOf(key.content to value))
    }

    private fun subclassSample(
        base: SerialDescriptor,
        subclass: SerialDescriptor,
        text: String,
        depth: Int,
    ): JsonObject? =
        objectSample(subclass, text, depth)?.let {
            JsonObject(it + (polymorphic.discriminator(base) to JsonPrimitive(subclass.serialName)))
        }

    private fun objectSample(
        type: SerialDescriptor,
        text: String,
        depth: Int,
    ): JsonObject? {
        if (depth >= MAX_DEPTH) return null
        val properties = LinkedHashMap<String, JsonElement>()
        for (index in 0 until type.elementsCount) {
            if (type.isElementOptional(index)) continue
            val element = type.getElementDescriptor(index)
            properties[type.getElementName(index)] =
                if (resolver.resolve(element).nullable) JsonNull else sample(element, text, depth + 1) ?: return null
        }
        return JsonObject(properties)
    }

    private companion object {
        /** Keeps a sample small: classes that require each other would otherwise multiply. */
        const val MAX_DEPTH = 4

        /** A plain text and one of each common type that is written as a checked text. */
        val TEXTS =
            listOf(
                "x",
                "2000-01-01",
                "2000-01-01T00:00:00",
                "2000-01-01T00:00:00Z",
                "00000000-0000-0000-0000-000000000001",
            )
    }
}
