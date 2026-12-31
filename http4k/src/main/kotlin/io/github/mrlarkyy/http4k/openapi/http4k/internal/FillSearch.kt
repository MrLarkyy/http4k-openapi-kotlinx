package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.descriptors.SerialDescriptor

/**
 * Where [ConstantDefaults] changes the leaves of one element: in the example when [within] is empty, otherwise inside
 * the values that the fills of the leaves [within] put in, each inside the one before it.
 *
 * @property index the element of the object.
 * @property supplied the optional properties that the input gives a value, whose defaults are therefore not judged.
 * @param equivalence tells whether two values are of one type.
 * @property tried the places inside those values that were changed already.
 */
internal class FillSearch(
    val index: Int,
    val supplied: Set<String>,
    private val equivalence: DescriptorEquivalence,
    val within: List<ExampleLeaf> = emptyList(),
    val tried: MutableSet<Any> = HashSet(),
) {
    /** The search inside what a fill of [leaf] put in, which leaves out the places in [tried]. */
    fun inside(
        leaf: ExampleLeaf,
        tried: MutableSet<Any>,
    ): FillSearch = FillSearch(index, supplied, equivalence, within + leaf, tried)

    /**
     * How far the search goes at [leaf], which bounds the values put inside each other and so the decodings. A type that
     * contains itself would be filled without end, so a value is put inside one of its own type once on the way down:
     * after that, a place of any type that was filled on the way is left as it is.
     */
    fun reachOf(leaf: ExampleLeaf): Reach {
        if (leaf.fills == null) return Reach.FILLED
        val types = within.mapNotNull { it.type }
        val hasOneInItsOwnType = types.indices.any { isIn(types[it], types.subList(0, it)) }
        return when {
            hasOneInItsOwnType && leaf.type != null && isIn(leaf.type, types) -> Reach.LEFT_AS_IT_IS
            within.size >= MAX_NESTED -> Reach.TOO_DEEP
            else -> Reach.FILLED
        }
    }

    // The equality of a sealed type does not cover its type arguments, and equivalence does not tell those that no element
    // shows.
    private fun isIn(
        type: SerialDescriptor,
        others: List<SerialDescriptor>,
    ): Boolean = others.any { it == type && equivalence.same(it, type) }

    /**
     * Whether what the fills of [leaf] put in is looked into where the fills of the last of [within] are, because they
     * put the same samples in the same place: another subclass in place of the one that was just put there.
     */
    fun isLookedIntoAbove(leaf: ExampleLeaf): Boolean = within.lastOrNull()?.let(leaf::fillsLike) == true

    /** What is done at a place that can be filled. */
    enum class Reach {
        /** Its fills are tried, and what they put there is looked into. */
        FILLED,

        /** Its fills are not tried and it is not judged, which ends a type that contains itself. */
        LEFT_AS_IT_IS,

        /** Its fills are not tried and what they would show is not known, so no default is kept. */
        TOO_DEEP,
    }

    companion object {
        /** The values that are put inside each other before no default is kept. */
        const val MAX_NESTED = 8
    }
}
