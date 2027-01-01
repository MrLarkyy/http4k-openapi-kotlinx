package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Keeps the defaults that the user left out out of the document: that of an [omitted] property of the class with that
 * serial name, and every default that holds a value of such a class, which would show the omitted value. A default
 * that cannot be told to be free of such a value is left out too.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class OmittedDefaults(
    private val omitted: Map<String, Set<String>>,
    private val polymorphic: PolymorphicDescriptors,
    private val resolver: ElementResolver,
) {
    /** The [defaults] of [definition] that may be written. */
    fun without(
        definition: WalkedSchema.Definition,
        defaults: Map<String, JsonElement>,
    ): Map<String, JsonElement> {
        if (omitted.isEmpty() || defaults.isEmpty()) return defaults
        val own = omitted[definition.descriptor.serialName].orEmpty()
        return defaults.filter { (property, value) ->
            property !in own && !propertyHolds(definition.descriptor, property, value)
        }
    }

    /**
     * Whether [value], written for [element], may hold a value of a class with an omitted property. This follows the
     * descriptors, because the schema model has neither value classes nor map keys nor what is behind an override.
     */
    private fun holds(
        element: SerialDescriptor,
        value: JsonElement,
    ): Boolean {
        var descriptor = element.nonNullOriginal
        var overridden = resolver.overrideOf(descriptor) != null
        // The walk of the schema has already failed for value classes without an end.
        while (descriptor.isInline) {
            // Also for null, which the property of the value class may be.
            if (descriptor.serialName in omitted) return true
            descriptor = descriptor.getElementDescriptor(0).nonNullOriginal
            overridden = overridden || resolver.overrideOf(descriptor) != null
        }
        val kind = descriptor.kind
        val isScalar = kind is PrimitiveKind || kind == SerialKind.ENUM
        return when {
            kind !is PolymorphicKind && descriptor.serialName in omitted -> value !is JsonNull

            isScalar -> value !is JsonPrimitive

            // Their descriptors do not say what the value is.
            overridden || descriptor.isUnknownType() -> true

            value is JsonNull -> false

            else -> structureHolds(descriptor, value)
        }
    }

    // A value that does not look like its descriptor may be anything, so it counts as holding such a class.
    private fun structureHolds(
        descriptor: SerialDescriptor,
        value: JsonElement,
    ): Boolean =
        when (descriptor.kind) {
            StructureKind.LIST -> {
                value !is JsonArray || value.any { holds(descriptor.getElementDescriptor(0), it) }
            }

            StructureKind.MAP -> {
                value !is JsonObject ||
                    value.any { (key, entry) ->
                        holds(descriptor.getElementDescriptor(0), JsonPrimitive(key)) ||
                            holds(descriptor.getElementDescriptor(1), entry)
                    }
            }

            StructureKind.CLASS, StructureKind.OBJECT -> {
                value !is JsonObject || value.any { (key, child) -> propertyHolds(descriptor, key, child) }
            }

            is PolymorphicKind -> {
                value !is JsonObject || subclassHolds(descriptor, value)
            }

            else -> {
                true
            }
        }

    private fun propertyHolds(
        descriptor: SerialDescriptor,
        name: String,
        value: JsonElement,
    ): Boolean {
        val index = descriptor.getElementIndex(name)
        return index == CompositeDecoder.UNKNOWN_NAME || holds(descriptor.getElementDescriptor(index), value)
    }

    private fun subclassHolds(
        base: SerialDescriptor,
        value: JsonObject,
    ): Boolean {
        val subclass = polymorphic.subclassOf(base, value) ?: return true
        return holds(subclass, JsonObject(value - polymorphic.discriminator(base)))
    }
}
