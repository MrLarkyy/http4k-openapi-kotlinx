package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Tells which defaults of one object are constant. A default is kept only when it never moved, although every other
 * value seen in the object was gone from its place in some decoding that was accepted and left something there, or has
 * no other value.
 *
 * The same holds inside a value that was put in place of a null, an empty collection, a left out property or another
 * subclass, by a sample or by the example, because a default may fall back to what that value happens to have. It holds
 * for one such value at a time, with each subclass that [ExampleSamples] can put in it: a fallback behind two empty
 * places, or behind a second subclass of a type that contains itself, is not seen. Neither is a condition that no value
 * meets, nor a part of a text that every accepted change keeps, nor a source outside the object.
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

        val combined =
            varyEach(leaves.of(descriptor, index, base), DecodedObject(base, first), shown, supplied) { leaf, filled, tried ->
                varyInside(index, leaf, filled, supplied, tried)
            }
        if (combined != base) combined[name]?.let { changed[name] = it }
    }

    /**
     * Changes each of the [found] leaves of the input of [unchanged] and drops the defaults not in [supplied] when a
     * value of one of them is gone neither then nor in [shown]. Every accepted object in which a leaf was filled is
     * passed to [onFilled], one for each group of fills, with the places that it already tried in the groups before.
     * Returns that input with all of the leaves changed.
     */
    private fun varyEach(
        found: List<ExampleLeaf>,
        unchanged: DecodedObject,
        shown: DecodedObject?,
        supplied: Set<String>,
        onFilled: (ExampleLeaf, DecodedObject, MutableSet<Any>) -> Unit,
    ): JsonObject {
        val base = unchanged.input
        val present = found.mapTo(HashSet()) { it.place }
        var combined: JsonElement = base
        for (leaf in found) {
            val accepted = LinkedHashMap<(JsonElement) -> JsonElement, DecodedObject>()
            for (variant in leaf.variants) {
                if (isDecided(supplied)) break
                val input = leaf.change(base, variant) as JsonObject
                if (input != base) run(input, supplied)?.let { accepted[variant] = it }
            }
            // A variant may change only some of the items at the place, so all of them together have to reach each value.
            val gone = HashSet<Any?>()
            val moving = accepted.filterValues { leaf.gone(unchanged, it).also(gone::addAll).isNotEmpty() }.keys
            val goneInShown = shown?.let { leaf.gone(unchanged, it) }.orEmpty()
            gone.addAll(goneInShown)
            val seen = leaf.seen(unchanged)
            val hasNoOther = leaf.finite && leaf.variants.isEmpty()
            val isSettled = hasNoOther || (seen.isNotEmpty() && gone.containsAll(seen))
            // Any other default may be computed from a value that never went away.
            if (!isSettled) kept.keys.retainAll(supplied)
            if (leaf.combines && moving.isNotEmpty()) combined = leaf.change(combined, moving.first())

            val fills = leaf.fills ?: continue
            val tried = HashSet<Any>()
            for (filled in fills.mapNotNull { group -> group.firstNotNullOfOrNull(accepted::get) }) {
                onFilled(leaf, filled, tried)
                // What was tried at these may have been another item, not the one that was filled.
                tried.removeAll(present)
            }
            if (shown != null && goneInShown.isNotEmpty()) onFilled(leaf, shown, HashSet())
        }
        return combined as JsonObject
    }

    /**
     * Changes the leaves of what [leaf] was filled with in [filled], because it may equal the fallback of a default. The
     * values that the constructors gave it are written out first, so that they change too. A place in it without a value
     * is filled, but not looked into again. The places in [tried] are left out, and those changed now are added: groups of
     * fills differ in one subclass, and to change all the rest in each of them would spend the budget on large examples.
     */
    private fun varyInside(
        index: Int,
        leaf: ExampleLeaf,
        filled: DecodedObject,
        supplied: Set<String>,
        tried: MutableSet<Any>,
    ) {
        if (isDecided(supplied)) return
        val name = descriptor.getElementName(index)
        val given = filled.input[name] ?: return
        val input = JsonObject(filled.input + (name to (filled.output[name]?.let { completed(given, it) } ?: given)))
        val written = if (input == filled.input) filled else run(input, supplied)
        if (written == null) {
            kept.keys.retainAll(supplied)
        } else {
            val inside = leaves.of(descriptor, index, input).filter { it.isInside(leaf) && it.place !in tried }
            inside.mapTo(tried) { it.place }
            varyEach(inside, written, null, supplied) { _, _, _ -> }
        }
    }

    /** Whether only defaults that are in [supplied], which no longer show what the constructor does, are left. */
    private fun isDecided(supplied: Set<String>): Boolean = supplied.containsAll(kept.keys)

    /** [output] with the properties that only the [input] it was decoded from has, as the output may leave defaults out. */
    private fun completed(
        input: JsonElement,
        output: JsonElement,
    ): JsonElement =
        when {
            input is JsonObject && output is JsonObject -> {
                JsonObject(input + output.mapValues { (name, value) -> input[name]?.let { completed(it, value) } ?: value })
            }

            input is JsonArray && output is JsonArray && input.size == output.size -> {
                JsonArray(input.zip(output, ::completed))
            }

            else -> {
                output
            }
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
