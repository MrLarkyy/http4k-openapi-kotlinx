package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.getPolymorphicDescriptors
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What [json] writes for a sealed or open polymorphic descriptor: its subclasses and the property that tells them apart. */
@OptIn(ExperimentalSerializationApi::class)
internal class PolymorphicDescriptors(
    private val json: Json,
) {
    /** The property that holds the serial name of the subclass, by the same rule as kotlinx.serialization. */
    fun discriminator(base: SerialDescriptor): String =
        base.annotations
            .filterIsInstance<JsonClassDiscriminator>()
            .firstOrNull()
            ?.discriminator
            ?: json.configuration.classDiscriminator

    /**
     * The schema name of [base]: a sealed one has its serial name, an open one the name of its base class, because its
     * serial name only wraps that name.
     */
    fun nameOf(base: SerialDescriptor): String {
        if (base.kind != PolymorphicKind.OPEN) return SchemaNames.of(base)
        val name = base.nonNullOriginal.capturedKClass?.simpleName
        requireNotNull(name) { "${SchemaNames.shorten(base.serialName)}: open polymorphism without a base class is not supported" }
        return SchemaNames.sanitize(name)
    }

    /** The descriptors of the concrete subclasses of [base], sorted by serial name; empty when none are known. */
    fun subclasses(base: SerialDescriptor): List<SerialDescriptor> = direct(base).sortedBy { it.serialName }

    /** The subclass that the discriminator of [value] names, or null. */
    fun subclassOf(
        base: SerialDescriptor,
        value: JsonObject,
    ): SerialDescriptor? {
        val serialName = (value[discriminator(base)] as? JsonPrimitive)?.content ?: return null
        return subclasses(base).firstOrNull { it.serialName == serialName }
    }

    private fun direct(base: SerialDescriptor): List<SerialDescriptor> =
        when (base.kind) {
            PolymorphicKind.SEALED -> sealedSubclasses(base.nonNullOriginal)
            PolymorphicKind.OPEN -> json.serializersModule.getPolymorphicDescriptors(base.nonNullOriginal)
            else -> emptyList()
        }

    // A sealed descriptor holds the discriminator and a value whose elements are the subclasses.
    private fun sealedSubclasses(base: SerialDescriptor): List<SerialDescriptor> {
        require(base.elementsCount == 2 && base.getElementName(0) == "type" && base.getElementName(1) == "value") {
            "${SchemaNames.shorten(base.serialName)}: this sealed serializer is not supported"
        }
        val value = base.getElementDescriptor(1)
        return (0 until value.elementsCount).flatMap { index ->
            val subclass = value.getElementDescriptor(index)
            if (subclass.kind == PolymorphicKind.SEALED) sealedSubclasses(subclass) else listOf(subclass)
        }
    }
}
