package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind

/**
 * Tells whether two descriptors lead to the same schema. Their own equality ignores element names, optionality, enum
 * entries and anything behind a nested class, so two types with one serial name would otherwise be taken as one.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DescriptorEquivalence(
    private val polymorphic: PolymorphicDescriptors,
    private val maxDepth: Int,
    maxDefinitions: Int,
) {
    private val maxPairs = maxOf(maxDefinitions, MIN_DEFINITIONS).toLong() * PAIRS_PER_DEFINITION

    /**
     * Whether everything reachable from [first] and [second] is the same. Fails with an [IllegalArgumentException] when
     * that takes more comparisons than any schema within the limits needs.
     */
    fun same(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean = same(first, second, 0, Met(first.serialName))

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
        assumed: Met,
    ): Boolean {
        if (first === second) return true
        if (first.serialName != second.serialName || first.kind != second.kind || first.isNullable != second.isNullable) return false
        // Lazy descriptors may never repeat; the walk rejects whatever is deeper than this.
        if (!assumed.add(first, second) || depth > maxDepth) return true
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

    /** The pairs compared so far in one call of [same], by the value of their descriptors. */
    private inner class Met(
        private val name: String,
    ) {
        private val pairs = HashSet<Pair<Key, Key>>()

        /** False when the pair was met before. */
        fun add(
            first: SerialDescriptor,
            second: SerialDescriptor,
        ): Boolean {
            if (!pairs.add(Key(first) to Key(second))) return false
            require(pairs.size <= maxPairs) {
                "${SchemaNames.shorten(name)}: more than $maxPairs descriptor comparisons are not supported"
            }
            return true
        }
    }

    /**
     * A generic class creates new child descriptors at every level, so identity would not recognise a recursion with two
     * self references before the depth limit. The equality of a descriptor covers its type arguments but not the element
     * names, optionality or nullability, which are added here.
     */
    private class Key(
        private val descriptor: SerialDescriptor,
    ) {
        private val elements =
            List(descriptor.elementsCount) { index ->
                val child = descriptor.getElementDescriptor(index)
                listOf(
                    descriptor.getElementName(index),
                    descriptor.isElementOptional(index),
                    child.serialName,
                    child.kind,
                    child.isNullable,
                )
            }

        override fun equals(other: Any?): Boolean =
            other is Key &&
                descriptor.isNullable == other.descriptor.isNullable &&
                elements == other.elements &&
                descriptor == other.descriptor

        override fun hashCode(): Int = 31 * descriptor.hashCode() + elements.hashCode()
    }

    private companion object {
        // Far more than the pairs of distinct types within the limits, and still quick to reach.
        const val MIN_DEFINITIONS = 1024
        const val PAIRS_PER_DEFINITION = 16
    }
}
