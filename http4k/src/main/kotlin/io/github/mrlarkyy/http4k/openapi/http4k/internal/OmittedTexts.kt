package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The texts in the [values] that constructors gave to omitted properties, each with its descriptor. Another default may
 * show one of them without reading the property, for instance through a shared constant. Numbers and the empty text are
 * too common to tell. The names of properties and subclasses are no texts of a value, but the keys of a map are. Where
 * the descriptor does not tell them apart, all count.
 *
 * @param isIncomplete whether the value of some omitted property could not be read, so any text may be from it.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class OmittedTexts(
    values: List<Pair<SerialDescriptor, JsonElement>>,
    private val polymorphic: PolymorphicDescriptors,
    private val resolver: ElementResolver,
    private val isIncomplete: Boolean,
) {
    private val texts = values.flatMapTo(HashSet()) { (element, value) -> textsOf(element, value) }.apply { remove("") }
    private val long = texts.filter { it.length >= MIN_PART_LENGTH }

    /**
     * Whether [default], written for [element], holds one of the texts, or a text with one of at least
     * [MIN_PART_LENGTH] characters in it, or any text at all when the omitted ones are not all known.
     */
    fun areIn(
        element: SerialDescriptor,
        default: JsonElement,
    ): Boolean {
        if (!isIncomplete && texts.isEmpty()) return false
        return textsOf(element, default).any { it.isNotEmpty() && (isIncomplete || it in texts || long.any(it::contains)) }
    }

    private fun textsOf(
        element: SerialDescriptor,
        value: JsonElement,
    ): List<String> {
        val resolved = resolver.resolve(element)
        val type = resolved.descriptor
        val kind = type.kind
        return when {
            resolved.override != null || type.isUnknownType() -> {
                allTexts(value)
            }

            kind == StructureKind.LIST && value is JsonArray -> {
                value.flatMap { textsOf(type.getElementDescriptor(0), it) }
            }

            kind == StructureKind.MAP && value is JsonObject -> {
                value.flatMap { (key, entry) -> textsOf(type.getElementDescriptor(1), entry) + key }
            }

            (kind == StructureKind.CLASS || kind == StructureKind.OBJECT) && value is JsonObject -> {
                textsOfProperties(type, value)
            }

            kind is PolymorphicKind && value is JsonObject -> {
                val subclass = polymorphic.subclassOf(type, value)
                if (subclass == null) allTexts(value) else textsOfProperties(subclass, JsonObject(value - polymorphic.discriminator(type)))
            }

            else -> {
                allTexts(value)
            }
        }
    }

    private fun textsOfProperties(
        type: SerialDescriptor,
        value: JsonObject,
    ): List<String> =
        value.flatMap { (name, child) ->
            val index = type.getElementIndex(name)
            if (index == CompositeDecoder.UNKNOWN_NAME) allTexts(child) + name else textsOf(type.getElementDescriptor(index), child)
        }

    private fun allTexts(value: JsonElement): List<String> =
        when (value) {
            is JsonArray -> value.flatMap(::allTexts)
            is JsonObject -> value.flatMap { (key, child) -> allTexts(child) + key }
            is JsonPrimitive -> if (value.isString) listOf(value.content) else emptyList()
        }

    private companion object {
        /** Shorter texts, such as a country code, are part of many others by chance. */
        const val MIN_PART_LENGTH = 4
    }
}
