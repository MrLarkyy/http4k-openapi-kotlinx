package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Tells whether two descriptors lead to the same schema. Their own equality ignores element names, optionality, enum
 * entries and anything behind a nested class, so two types with one serial name would otherwise be taken as one.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DescriptorEquivalence(
    private val polymorphic: PolymorphicDescriptors,
    private val maxDepth: Int,
) {
    /** Whether everything reachable from [first] and [second] is the same. */
    fun same(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean = same(first, second, 0, IdentityHashMap())

    /** Whether the two are one class with other type arguments: same serial name, element names and optionality. */
    fun isOtherInstantiation(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        first.serialName == second.serialName &&
            first.kind == second.kind &&
            (first.kind == StructureKind.CLASS || first.kind == StructureKind.OBJECT) &&
            sameShape(first, second)

    private fun sameShape(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        first.elementsCount == second.elementsCount &&
            (0 until first.elementsCount).all { index ->
                first.getElementName(index) == second.getElementName(index) &&
                    first.isElementOptional(index) == second.isElementOptional(index)
            }

    // A pair met again is assumed to be the same, which ends the walk of recursive types.
    private fun same(
        first: SerialDescriptor,
        second: SerialDescriptor,
        depth: Int,
        assumed: IdentityHashMap<SerialDescriptor, MutableSet<SerialDescriptor>>,
    ): Boolean {
        if (first === second) return true
        if (first.serialName != second.serialName || first.kind != second.kind || first.isNullable != second.isNullable) return false
        val met = !assumed.getOrPut(first) { Collections.newSetFromMap(IdentityHashMap()) }.add(second)
        // Lazy descriptors may never repeat; the walk rejects whatever is deeper than this.
        if (met || depth > maxDepth) return true
        if (first.kind is PolymorphicKind) {
            val firstSubclasses = polymorphic.subclasses(first)
            val secondSubclasses = polymorphic.subclasses(second)
            return firstSubclasses.size == secondSubclasses.size &&
                firstSubclasses.indices.all { same(firstSubclasses[it], secondSubclasses[it], depth + 1, assumed) }
        }
        return sameShape(first, second) &&
            (0 until first.elementsCount).all { index ->
                same(first.getElementDescriptor(index), second.getElementDescriptor(index), depth + 1, assumed)
            }
    }
}
