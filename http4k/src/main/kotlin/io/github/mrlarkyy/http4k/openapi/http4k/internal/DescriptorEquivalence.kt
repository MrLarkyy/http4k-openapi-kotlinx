package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass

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
    ): Boolean = Comparison(first.serialName).same(first, second, 0)

    /**
     * Whether the two are one type with other type arguments: same serial name and either a class or object with the
     * same element names and optionality, or a sealed type with the same discriminator whose subclasses, in order, are
     * such classes.
     */
    fun isOtherInstantiation(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        first.serialName == second.serialName &&
            first.kind == second.kind &&
            when (first.kind) {
                StructureKind.CLASS, StructureKind.OBJECT -> sameShape(first, second)
                PolymorphicKind.SEALED -> sameSubclasses(first, second)
                else -> false
            }

    private fun sameSubclasses(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean {
        val firstSubclasses = polymorphic.subclasses(first)
        val secondSubclasses = polymorphic.subclasses(second)
        return polymorphic.discriminator(first) == polymorphic.discriminator(second) &&
            firstSubclasses.size == secondSubclasses.size &&
            firstSubclasses.indices.all { isOtherInstantiation(firstSubclasses[it], secondSubclasses[it]) }
    }

    private fun sameShape(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        first.elementsCount == second.elementsCount &&
            (0 until first.elementsCount).all { index ->
                first.getElementName(index) == second.getElementName(index) &&
                    first.isElementOptional(index) == second.isElementOptional(index)
            }

    private fun differ(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        first.serialName != second.serialName || first.kind != second.kind || first.isNullable != second.isNullable ||
            // The serial name of a contextual descriptor holds only the simple name of its class.
            first.isInline != second.isInline || first.capturedKClass != second.capturedKClass

    // Whether the two look the same down to the given number of levels below them.
    private fun agree(
        first: SerialDescriptor,
        second: SerialDescriptor,
        levels: Int,
    ): Boolean = first === second || (!differ(first, second) && sameShape(first, second) && childrenAgree(first, second, levels))

    private fun childrenAgree(
        first: SerialDescriptor,
        second: SerialDescriptor,
        levels: Int,
    ): Boolean =
        levels == 0 ||
            (0 until first.elementsCount).all { index ->
                agree(first.getElementDescriptor(index), second.getElementDescriptor(index), levels - 1)
            }

    /** One call of [same]. */
    private inner class Comparison(
        private val name: String,
    ) {
        // Pairs found equal. Whatever they assumed holds too when the whole comparison succeeds.
        private val finished = HashSet<Identical>()

        // The pairs that are being compared at the moment, by the value of their descriptors.
        private val open = HashMap<Pair<Key, Key>, MutableList<Identical>>()
        private var count = 0L

        fun same(
            first: SerialDescriptor,
            second: SerialDescriptor,
            depth: Int,
        ): Boolean {
            if (first === second) return true
            if (differ(first, second)) return false
            val pair = Identical(first, second)
            if (pair in finished) return true
            val alike = open.getOrPut(Key(first) to Key(second)) { ArrayList() }
            // A pair that is met again below itself is assumed to be the same, which ends the walk of recursive types.
            if (alike.any { agree(first, it.first, REPEAT_LEVELS) && agree(second, it.second, REPEAT_LEVELS) }) return true
            // Lazy descriptors may never repeat; the walk rejects whatever is deeper than this. Their own equality still
            // covers the type arguments.
            if (depth > maxDepth) return first == second
            require(++count <= maxPairs) {
                "${SchemaNames.shorten(name)}: more than $maxPairs descriptor comparisons are not supported"
            }
            alike.add(pair)
            val result = sameChildren(first, second, depth + 1)
            alike.removeAt(alike.lastIndex)
            if (result) finished.add(pair)
            return result
        }

        private fun sameChildren(
            first: SerialDescriptor,
            second: SerialDescriptor,
            depth: Int,
        ): Boolean {
            if (first.kind is PolymorphicKind) {
                val firstSubclasses = polymorphic.subclasses(first)
                val secondSubclasses = polymorphic.subclasses(second)
                return polymorphic.discriminator(first) == polymorphic.discriminator(second) &&
                    firstSubclasses.size == secondSubclasses.size &&
                    firstSubclasses.indices.all { same(firstSubclasses[it], secondSubclasses[it], depth) }
            }
            return sameShape(first, second) &&
                (0 until first.elementsCount).all { index ->
                    same(first.getElementDescriptor(index), second.getElementDescriptor(index), depth)
                }
        }
    }

    /** Two descriptors, equal to another pair only when they are the same objects. */
    private class Identical(
        val first: SerialDescriptor,
        val second: SerialDescriptor,
    ) {
        override fun equals(other: Any?): Boolean = other is Identical && first === other.first && second === other.second

        override fun hashCode(): Int = 31 * System.identityHashCode(first) + System.identityHashCode(second)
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
                    child.isInline,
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

        // How far a repeated pair is looked into, because equality of descriptors says little about what is below.
        const val REPEAT_LEVELS = 3
    }
}
