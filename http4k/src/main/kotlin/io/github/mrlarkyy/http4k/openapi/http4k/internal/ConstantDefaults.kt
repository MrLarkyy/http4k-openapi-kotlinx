package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Tells which defaults of one object are constant. A default is kept only when it never moved, although every other
 * value seen in the object was gone from its place in some decoding that was accepted and left something there, or has
 * no other value.
 *
 * @param descriptor the class of the object.
 * @param example the object as the example has it.
 * @param stripped [example] without its optional properties.
 * @param first what [stripped] is decoded to.
 * @param candidates the defaults to judge, by property.
 * @param decode decodes other JSON of the object, or returns null when that is rejected or the budget is spent.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ConstantDefaults(
    private val descriptor: SerialDescriptor,
    private val example: JsonObject,
    private val stripped: JsonObject,
    private val first: JsonObject,
    candidates: Map<String, JsonElement>,
    private val leaves: ExampleLeaves,
    private val budget: DecodingBudget,
    private val decode: (JsonObject) -> JsonObject?,
) {
    private val kept = LinkedHashMap(candidates)

    // Every element with all its leaves changed at once.
    private val changed = LinkedHashMap<String, JsonElement>()

    /** The candidates that are constant; none when the budget ends before all is tried. */
    fun find(): Map<String, JsonElement> {
        run(stripped, emptySet())
        for (index in 0 until descriptor.elementsCount) {
            if (kept.isEmpty()) return kept
            vary(index)
        }
        varyTogether()
        return kept
    }

    /** Decodes [input], in which the optional properties [supplied] have a value, and drops the defaults that differ. */
    private fun run(
        input: JsonObject,
        supplied: Set<String>,
    ): DecodedObject? {
        val result = decode(input)
        if (budget.isSpent) kept.clear()
        if (result == null) return null
        kept.entries.removeIf { (name, value) -> name !in supplied && result[name] != value }
        return DecodedObject(input, result)
    }

    /** Changes the leaves of element [index] one at a time. */
    private fun vary(index: Int) {
        val name = descriptor.getElementName(index)
        val optional = descriptor.isElementOptional(index)
        val supplied = if (optional) setOf(name) else emptySet()
        val default = if (optional) first[name] else null
        val base = if (default == null) stripped else JsonObject(stripped + (name to default))
        // The value of the example is known to be accepted, which a changed one may not be.
        val given = if (optional) example[name] else null
        val asGiven = if (given == null || given == default) base else JsonObject(stripped + (name to given))
        val shown = if (asGiven == base) null else run(asGiven, supplied)

        val found = leaves.of(descriptor, index, base)
        val combined = varyEach(found, DecodedObject(base, first), shown, supplied)
        if (combined != base) combined[name]?.let { changed[name] = it }
        if (found.none { it.absent }) return
        // A value put in an absent place may share a part with the default there, so its own leaves have to move too.
        val filled = if (shown == null) setOf(combined) else setOf(combined, asGiven)
        for (input in filled - base) {
            val result = run(input, supplied)
            if (result == null) {
                kept.keys.retainAll(supplied)
            } else {
                varyEach(leaves.of(descriptor, index, input), result, null, supplied)
            }
        }
    }

    /**
     * Changes each of the [found] leaves of the input of [unchanged] and drops the defaults not in [supplied] when a
     * value of one of them is gone neither then nor in [shown]. Returns that input with all of the leaves changed.
     */
    private fun varyEach(
        found: List<ExampleLeaf>,
        unchanged: DecodedObject,
        shown: DecodedObject?,
        supplied: Set<String>,
    ): JsonObject {
        val base = unchanged.input

        fun goneWith(
            leaf: ExampleLeaf,
            variant: (JsonElement) -> JsonElement,
        ): Set<Any?> {
            if (supplied.containsAll(kept.keys)) return emptySet()
            val input = leaf.change(base, variant) as JsonObject
            if (input == base) return emptySet()
            return run(input, supplied)?.let { leaf.gone(unchanged, it) }.orEmpty()
        }

        var combined: JsonElement = base
        for (leaf in found) {
            val gone = HashSet<Any?>()
            // A variant may change only some of the items at the place, so all of them together have to reach each value.
            val moving = leaf.variants.filter { variant -> goneWith(leaf, variant).also(gone::addAll).isNotEmpty() }
            if (shown != null) gone.addAll(leaf.gone(unchanged, shown))
            val seen = leaf.seen(unchanged)
            val hasNoOther = leaf.finite && leaf.variants.isEmpty()
            val isSettled = hasNoOther || (seen.isNotEmpty() && gone.containsAll(seen))
            // Any other default may be computed from a value that never went away.
            if (!isSettled) kept.keys.retainAll(supplied)
            if (leaf.combines && moving.isNotEmpty()) combined = leaf.change(combined, moving.first())
        }
        return combined as JsonObject
    }

    /** Changes everything at once, for a default that depends on two values such as `a && b`. */
    private fun varyTogether() {
        val optional = (0 until descriptor.elementsCount).filter(descriptor::isElementOptional).map(descriptor::getElementName).toSet()
        run(JsonObject(stripped + (changed - optional)), emptySet())
        for (name in kept.keys.toList()) {
            val others = changed - name
            run(JsonObject(stripped + others), others.keys)
        }
    }
}
