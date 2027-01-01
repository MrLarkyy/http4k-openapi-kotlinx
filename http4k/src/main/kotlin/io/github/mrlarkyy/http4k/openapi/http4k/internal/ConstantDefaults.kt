package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Tells which defaults of the objects of one class are constant. A default is kept only when it never moved in any of
 * them, although every other value seen in the objects was gone from its place in some decoding that was accepted and
 * left something there, or has no other value. The objects change together, as the items of one list do, so that their
 * number does not multiply the decodings.
 *
 * An optional property is changed from its default and from the value that the example gives it. When that value is
 * rejected alone, the other given values are put beside it, and each of them is left out in turn.
 *
 * The same holds inside a value that was put in place of a null, an empty collection, a left out property or another
 * subclass, by a sample or by the example, because a default may fall back to what that value happens to have, and
 * inside every value that is put in such a value in turn. Whatever is put in is looked into, or no default is kept:
 * when a place would be filled inside more than [FillSearch.MAX_NESTED] such values, when no sample of some group is
 * accepted, and when the budget ends. A decoding in which an object does not come out as itself counts as rejected, but
 * the objects that are left still tell which defaults differ.
 *
 * A contextual value has more features than any changes of its text show, so the objects of every decoding that is
 * accepted are also decoded without the value, and without all values of one class that are equal there, as [run] and
 * [dropReaders] tell. What the entries of a collection have in common is shown by one more of them and by another
 * order, as [isGrown] tells.
 *
 * Not seen is what no value shows: a comparison with a whole value that is not tried, or of two values that no run
 * makes equal, a fallback behind a place that [FillSearch.reachOf] leaves as it is, which a type that contains itself
 * needs to end, a condition that no accepted value meets or that needs two places changed at once, such as two parts of
 * a second item that is made up, also when it only hides the read of a contextual value, a condition that hides such a
 * read and that none of the first three changes of a text or of a contextual value meets, as [lateChanges] tells, a part
 * of a text that every accepted change keeps, a condition on another computed default, a size more than two entries
 * away, and a source outside the object.
 *
 * @param descriptor the class of the objects.
 * @param examples the objects as the example has them, none inside another one.
 * @param stripped the [examples] without their optional properties.
 * @param first what each of the [stripped] is decoded to.
 * @param candidates the defaults to judge, by property.
 * @param equivalence tells whether a value is put inside one of its own type.
 * @param isAcceptedWithNulls whether other JSON of the objects is accepted, in which a contextual value may be null; false
 * when the budget is spent, and where a rejected object would not fail the decoding.
 * @param decode decodes other JSON of the objects, or returns null when that is rejected or the budget is spent.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ConstantDefaults(
    private val descriptor: SerialDescriptor,
    private val examples: List<JsonObject>,
    private val stripped: List<JsonObject>,
    private val first: List<JsonObject>,
    candidates: Map<String, JsonElement>,
    private val leaves: ExampleLeaves,
    private val equivalence: DescriptorEquivalence,
    private val budget: DecodingBudget,
    private val isAcceptedWithNulls: (List<JsonObject>) -> Boolean,
    private val decode: (List<JsonObject>) -> DecodedObjects?,
) {
    private val kept = LinkedHashMap(candidates)
    private val contextuals = leaves.contextualsOf(descriptor)

    // What each object has in an element with all its leaves changed at once.
    private val changed = LinkedHashMap<String, List<JsonElement?>>()

    /** The candidates that are constant; none when the budget ends before all is tried. */
    fun find(): Map<String, JsonElement> {
        // Accepted before, so a class that rejects them now does not always do the same.
        if (run(JsonArray(stripped), emptySet()) == null) kept.clear()
        // A default may read a value only beside another one that the example has in place of a default.
        if (examples != first) dropReadersOfEach(DecodedObjects(JsonArray(examples), JsonArray(examples)), emptySet())
        for (index in 0 until descriptor.elementsCount) {
            if (kept.isEmpty()) return kept
            vary(index)
        }
        varyTogether()
        return kept
    }

    /**
     * Decodes [input], in which the optional properties [supplied] have a value, and drops the defaults that differ. Null
     * when an object is rejected or lost. What is accepted may meet a condition under which a default reads a contextual
     * value, so it is also decoded without each of these: every decoding that the serializer accepted, also that of one
     * object without the others and one that lost an object, whatever became of the whole. This is the only place that
     * decodes changed objects, so that none is accepted without that look, except after a change that [isLate] tells.
     *
     * @param varied the property whose value the input changes, when it is one alone.
     */
    private fun run(
        input: JsonArray,
        supplied: Set<String>,
        varied: String? = null,
        isLate: Boolean = false,
    ): DecodedObjects? {
        val result = decode(objectsIn(input))
        if (budget.isSpent) kept.clear()
        if (result == null) return null
        val shown = objectsIn(result.output)
        kept.entries.removeIf { (name, value) -> name !in supplied && shown.any { it[name] != value } }
        if (!isLate) result.accepted.forEach { dropReadersOfEach(it, supplied, varied) }
        return result.takeIf { it.isComplete }
    }

    /** Those changes of a place with many, such as a text, after which the contextual values are not left out. */
    private fun ExampleLeaf.lateChanges(): List<(JsonElement) -> JsonElement> =
        if (finite || changes.size <= MAX_ALL_TELLING) emptyList() else changes.drop(MAX_TELLING)

    /**
     * [dropReaders] for each contextual value alone, except that of the property [varied], which [decoded] shows changed,
     * and for those together that are equal in [decoded], as [ExampleLeaves.missingTogether] tells.
     */
    private fun dropReadersOfEach(
        decoded: DecodedObjects,
        supplied: Set<String>,
        varied: String? = null,
    ) {
        if (contextuals.isEmpty()) return
        for (missing in leaves.missingTogether(contextuals, objectsIn(decoded.input) + objectsIn(decoded.output))) {
            if (missing != setOf(varied)) dropReaders(decoded, supplied, missing)
        }
    }

    /**
     * Drops the defaults that are not [supplied] and cannot be computed when the contextual values of the properties
     * [missing] are null in the accepted objects [decoded], which have all other values written out. When the objects are
     * rejected without all of these defaults, each one is left out alone. If the class itself reads the value, every one
     * is rejected. If none is, one of them only needs another one, which tells nothing about the value. When the objects
     * did not all come out as themselves and [allWrittenOut] cannot tell what they became, none of these defaults is kept.
     */
    private fun dropReaders(
        decoded: DecodedObjects,
        supplied: Set<String>,
        missing: Set<String>,
    ) {
        if (isDecided(supplied)) return
        val nulls = missing.associateWith { JsonNull }
        val objects = allWrittenOut(decoded, nulls)
        val judged = kept.filter { (name, value) -> name !in supplied && objects.orEmpty().any { it[name] == value } }

        fun isAcceptedWithout(names: Set<String>): Boolean =
            isAcceptedWithNulls(
                objects.orEmpty().map { shown ->
                    JsonObject(shown.filterNot { (name, value) -> name in names && value == judged[name] } + nulls)
                },
            )
        if (objects == null) {
            kept.keys.retainAll(supplied)
        } else if (judged.isNotEmpty() && !isAcceptedWithout(judged.keys)) {
            for (name in judged.keys) {
                if (judged.size == 1 || !isAcceptedWithout(setOf(name))) kept.remove(name)
            }
        }
        if (budget.isSpent) kept.clear()
    }

    /**
     * The objects of [decoded] with all that the constructors gave them. Those that did not all come out as themselves
     * have nothing written out, so they are first decoded with the [nulls] as they were given, which computes every
     * default at once: there is nothing to tell when that is accepted. When it is rejected, what the constructors gave is
     * taken from the objects that are left, each for the one that was given at its index. They need not be at their
     * places, which does no harm: [run] has dropped every default in which two of them differ, and each of a few
     * different ones was also decoded without the others. Null when another number of them is left, so that it is not
     * known which one read the value.
     */
    private fun allWrittenOut(
        decoded: DecodedObjects,
        nulls: Map<String, JsonElement>,
    ): List<JsonObject>? {
        if (decoded.isComplete) return objectsIn(completed(decoded.input, decoded.output) as JsonArray)
        val given = objectsIn(decoded.input)
        val left = objectsIn(decoded.output)
        return when {
            isAcceptedWithNulls(given.map { JsonObject(it + nulls) }) -> emptyList()
            given.size == left.size -> given.zip(left) { input, shown -> JsonObject(shown + input) }
            else -> null
        }
    }

    private fun objectsIn(array: JsonArray): List<JsonObject> = array.map { it as JsonObject }

    /** The stripped objects, each with the [values] for its index. */
    private fun strippedWith(values: (Int) -> Map<String, JsonElement>): JsonArray =
        JsonArray(stripped.mapIndexed { at, value -> JsonObject(value + values(at)) })

    /** Changes the leaves of element [index] one at a time, from its default and from what the example has there. */
    private fun vary(index: Int) {
        val name = descriptor.getElementName(index)
        val optional = descriptor.isElementOptional(index)
        val supplied = if (optional) setOf(name) else emptySet()

        fun valueIn(value: JsonObject): Map<String, JsonElement> = value[name]?.let { mapOf(name to it) }.orEmpty()

        fun defaultAt(at: Int): Map<String, JsonElement> = valueIn(first[at])

        val base = if (optional) strippedWith(::defaultAt) else JsonArray(stripped)
        val asGiven = if (optional) strippedWith { at -> valueIn(examples[at]).ifEmpty { defaultAt(at) } } else base
        val unchanged = DecodedObjects(base, JsonArray(first))
        // The value of the example is known to be accepted, which a changed one may not be.
        val shown = if (asGiven == base) null else run(asGiven, supplied)

        val combined = varyElement(index, unchanged, shown, supplied)
        if (combined != base) changed[name] = objectsIn(combined).map { it[name] }
        if (shown != null) {
            varyElement(index, shown, unchanged, supplied)
        } else if (asGiven != base && !budget.isSpent) {
            varyWithOthers(index)
        }
    }

    private fun varyElement(
        index: Int,
        unchanged: DecodedObjects,
        shown: DecodedObjects?,
        supplied: Set<String>,
    ): JsonArray {
        val found = leaves.of(descriptor, index, objectsIn(unchanged.input))
        return varyEach(found, unchanged, shown, FillSearch(index, supplied, equivalence))
    }

    /**
     * Changes the leaves of the value that the example has in the optional element [index] and that is rejected without
     * the other values of the example, with which it is known to be accepted.
     */
    private fun varyWithOthers(index: Int) {
        val given =
            examples.mapIndexed { at, example ->
                example.filter { (name, value) -> name !in stripped[at] && value != first[at][name] }
            }
        val names = given.flatMapTo(LinkedHashSet()) { it.keys }
        varyAsGiven(index, given, kept.keys - names)
        val name = descriptor.getElementName(index)
        if (given.all { it[name] == null || it[name] is JsonPrimitive }) return
        // The default of one of the others may come from what is inside the value, and shows only while that one is absent.
        for (other in names - name) {
            if (other in kept) varyAsGiven(index, given.map { it - other }, setOf(other))
        }
    }

    /** Judges the defaults [judged] by the leaves of element [index] while the optional properties have the values [given]. */
    private fun varyAsGiven(
        index: Int,
        given: List<Map<String, JsonElement>>,
        judged: Set<String>,
    ) {
        val supplied = given.flatMapTo(HashSet()) { it.keys } + (kept.keys - judged)
        val unchanged = run(strippedWith { at -> given[at] }, supplied)
        if (unchanged == null) {
            kept.keys.removeAll(judged)
        } else {
            varyElement(index, unchanged, null, supplied)
        }
    }

    /**
     * Changes each of the [found] leaves of the input of [unchanged] and drops the defaults that are not supplied when a
     * value of one of them is gone neither then nor in [shown], or when a fill was not looked into. Every accepted input
     * in which a leaf was filled is looked into by [varyInside], one for each group of fills. Returns that input with all
     * of the leaves changed.
     */
    private fun varyEach(
        found: List<ExampleLeaf>,
        unchanged: DecodedObjects,
        shown: DecodedObjects?,
        search: FillSearch,
    ): JsonArray {
        val supplied = search.supplied
        val varied = descriptor.getElementName(search.index)
        val base = unchanged.input
        val present = found.mapTo(HashSet()) { it.place }
        var combined = base
        for (leaf in found) {
            val reach = search.reachOf(leaf)
            val fills = if (reach == FillSearch.Reach.FILLED) leaf.fills.orEmpty() else emptyList()
            val accepted = LinkedHashMap<(JsonElement) -> JsonElement, DecodedObjects>()
            // Several changes may make the same input, which is decoded once.
            val decoded = HashMap<JsonArray, DecodedObjects?>()
            val late = leaf.lateChanges()
            for (variant in leaf.changes + fills.flatten()) {
                if (isDecided(supplied)) break
                val input = leaf.changed(base, variant)
                if (input == base) continue
                if (input !in decoded) decoded[input] = run(input, supplied, varied, isLate = variant in late)
                accepted[variant] = decoded[input] ?: continue
            }
            // A variant may change only some of the items at the place, so all of them together have to reach each value.
            val gone = HashSet<Any?>()
            val moving = accepted.filterValues { leaf.gone(unchanged, it).also(gone::addAll).isNotEmpty() }.keys
            if (shown != null) gone.addAll(leaf.gone(unchanged, shown))
            val seen = leaf.seen(unchanged)
            gone.addAll(goneAlone(leaf, unchanged, seen - gone, search, decoded.keys))
            val hasNoOther = leaf.finite && leaf.variants.isEmpty()
            val isAllGone = seen.isNotEmpty() && gone.containsAll(seen)
            // No value of a group, which may be the only one with some subclass, was accepted and looked into.
            val isSkipped = fills.any { group -> group.isNotEmpty() && group.none(accepted::containsKey) }
            // Any other default may be computed from a value that never went away, or from one that was never there.
            val isUncertain =
                when (reach) {
                    FillSearch.Reach.FILLED -> {
                        isSkipped || !(hasNoOther || (isAllGone && isGrown(leaf, unchanged, accepted.values, shown, search, decoded)))
                    }

                    FillSearch.Reach.LEFT_AS_IT_IS -> {
                        false
                    }

                    FillSearch.Reach.TOO_DEEP -> {
                        true
                    }
                }
            if (isUncertain) kept.keys.retainAll(supplied)
            if (leaf.combines && moving.isNotEmpty()) combined = leaf.changed(combined, moving.first())

            if (leaf.fills == null || reach != FillSearch.Reach.FILLED || search.isLookedIntoAbove(leaf)) continue
            // The groups of one fill in the example share the places that they tried; the fills inside share all of them.
            val tried = if (search.within.isEmpty()) HashSet() else search.tried
            for (filled in fills.mapNotNull { group -> group.firstNotNullOfOrNull(accepted::get) }) {
                varyInside(leaf, filled, present, search.inside(leaf, tried))
            }
        }
        return combined
    }

    private fun ExampleLeaf.changed(
        objects: JsonArray,
        variant: (JsonElement) -> JsonElement,
    ): JsonArray = change(objects, variant) as JsonArray

    /**
     * Whether a larger size than in [unchanged] was accepted at the place of [leaf], where that has to be seen. Unless
     * one of [accepted] has it, the changed entries are added in turn until one does. A default may compare the entries,
     * so a plain copy of the last one is added in any case, but only counts when no changed one is accepted, and so does
     * the value [shown] in the example. What counts is decoded once more with its last entry in front, and so is a full
     * collection as it was.
     *
     * @param decoded what each input tried so far was decoded to, to which those tried here are added.
     */
    private fun isGrown(
        leaf: ExampleLeaf,
        unchanged: DecodedObjects,
        accepted: Collection<DecodedObjects>,
        shown: DecodedObjects?,
        search: FillSearch,
        decoded: MutableMap<JsonArray, DecodedObjects?>,
    ): Boolean {
        val growth = leaf.growth ?: return true
        val supplied = search.supplied
        val varied = descriptor.getElementName(search.index)

        fun decodedWith(variant: (JsonElement) -> JsonElement): DecodedObjects? {
            val input = leaf.changed(unchanged.input, variant)
            if (input == unchanged.input) return unchanged.takeIf { growth.isFull }
            if (input !in decoded && !isDecided(supplied)) decoded[input] = run(input, supplied, varied)
            return decoded[input]
        }

        fun copied(way: (JsonElement, (JsonElement) -> JsonElement) -> JsonElement): (JsonElement) -> JsonElement =
            { value -> way(value) { it } }

        val larger = accepted.firstOrNull { leaf.hasGrown(unchanged, it) }
        // The copy goes under the first key that is free when a larger size is accepted already, else under the first key
        // that is accepted with it.
        val way =
            if (larger != null) {
                growth.ways.firstOrNull { leaf.changed(unchanged.input, copied(it)) != unchanged.input }
            } else {
                growth.ways.firstOrNull { decodedWith(copied(it)) != null } ?: growth.ways.singleOrNull()
            }
        val copy = way?.let { decodedWith(copied(it)) }

        fun DecodedObjects.counts(): Boolean = growth.isFull || leaf.hasGrown(unchanged, this)

        val added =
            if (larger != null || way == null) {
                null
            } else {
                growth.entries.firstNotNullOfOrNull { entry -> decodedWith { way(it, entry) }?.takeIf { it.counts() } }
                    ?: copy?.takeIf { it.counts() }
            }
        val grown = larger ?: added ?: shown?.takeIf { leaf.hasGrown(unchanged, it) } ?: return false
        // An entry added to a full set is one that it has already, which moves none of them.
        for (base in listOfNotNull(grown.input, unchanged.input.takeIf { growth.isFull })) {
            // Without a look at [decoded], as a map equals itself in another order.
            growth.inFront.any { !isDecided(supplied) && run(leaf.changed(base, it), supplied, varied) != null }
        }
        return true
    }

    /**
     * Those of the values [left] at the place of [leaf] that go away when nothing else at the place changes. The check of
     * one object may reject what the others accept. The inputs [tried] already are not decoded again.
     */
    private fun goneAlone(
        leaf: ExampleLeaf,
        unchanged: DecodedObjects,
        left: Set<Any?>,
        search: FillSearch,
        tried: Set<JsonArray>,
    ): Set<Any?> {
        val supplied = search.supplied
        val varied = descriptor.getElementName(search.index)
        val late = leaf.lateChanges()
        val gone = HashSet<Any?>()
        for (value in left.filterIsInstance<JsonElement>().take(MAX_ALONE)) {
            for (change in leaf.changes) {
                if (isDecided(supplied) || value in gone) break
                val input = leaf.changed(unchanged.input) { if (it == value) change(it) else it }
                if (input == unchanged.input || input in tried) continue
                run(input, supplied, varied, isLate = change in late)?.let { gone.addAll(leaf.gone(unchanged, it)) }
            }
        }
        return gone
    }

    /**
     * Changes the leaves of what [leaf] was filled with in [filled], because it may equal the fallback of a default, and
     * looks the same way into every value that a fill puts in it in turn, as far as [FillSearch.reachOf] lets fill. The
     * values that the constructors gave it are written out first, so that they change too.
     *
     * A place that an earlier group of fills tried is only changed together with all other such places: the groups differ
     * in one subclass, and to change all the rest one at a time in each of them would spend the budget on large examples.
     * One of the [present] places, which had a value before the fill, is changed again, because what was tried there may
     * have been another item than the one filled.
     */
    private fun varyInside(
        leaf: ExampleLeaf,
        filled: DecodedObjects,
        present: Set<Any>,
        search: FillSearch,
    ) {
        val supplied = search.supplied
        if (isDecided(supplied)) return
        val name = descriptor.getElementName(search.index)
        val input = JsonArray(objectsIn(filled.input).zip(objectsIn(filled.output)) { given, shown -> writtenOut(name, given, shown) })
        val written = if (input == filled.input) filled else run(input, supplied, name)
        if (written == null) {
            kept.keys.retainAll(supplied)
        } else {
            // Several leaves share a place, so the places are added only once all of them are chosen.
            val (inside, skipped) =
                leaves
                    .of(descriptor, search.index, objectsIn(written.input))
                    .filter { it.isInside(leaf) }
                    .partition { it.place in present || it.place !in search.tried }
            changeAgain(skipped, written.input, supplied)
            inside.mapTo(search.tried) { it.place }
            varyEach(inside, written, null, search)
        }
    }

    /** The object [given] with all that the constructors added to its property [name] in [shown], which it was decoded to. */
    private fun writtenOut(
        name: String,
        given: JsonObject,
        shown: JsonObject,
    ): JsonObject {
        val value = given[name] ?: return given
        return JsonObject(given + (name to (shown[name]?.let { completed(value, it) } ?: value)))
    }

    /**
     * Changes all of the [tried] leaves in [input] at once, or one at a time when that is rejected. A default may come
     * from one of them only beside the subclass that this group of fills put in.
     */
    private fun changeAgain(
        tried: List<ExampleLeaf>,
        input: JsonArray,
        supplied: Set<String>,
    ) {
        val changing = tried.filter { it.combines && it.fills == null && it.changes.isNotEmpty() }
        val together = changing.fold(input) { result, leaf -> leaf.changed(result, leaf.changes.first()) }
        if (together == input || run(together, supplied) != null) return
        for (leaf in changing) leaf.changes.firstNotNullOfOrNull { run(leaf.changed(input, it), supplied) }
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

        fun strippedWithAll(values: Map<String, List<JsonElement?>>): JsonArray =
            strippedWith { at -> values.mapNotNull { (name, all) -> all[at]?.let { name to it } }.toMap() }
        run(strippedWithAll(changed - optional), emptySet())
        for (name in kept.keys.toList()) {
            val others = changed - name
            run(strippedWithAll(others), others.keys)
        }
        contextuals.keys
            .groupBy(contextuals::get)
            .values
            .filter { it.size > 1 }
            .forEach(::varyAlike)
    }

    /**
     * Gives the contextual properties [names] of one class the same value, which no change of one of them does, for a
     * default that compares them or reads them only when they are equal: [run] then also decodes the objects without all
     * of them. Where the example has them equal, its first decoding did that.
     */
    private fun varyAlike(names: List<String>) {
        if (kept.isEmpty()) return
        val input = strippedWith { at -> names.associateWith { stripped[at].getValue(names.first()) } }
        if (input != JsonArray(stripped)) run(input, emptySet())
    }

    private companion object {
        /** A number or a size has no more changes than this, and after each accepted one a contextual value is left out. */
        const val MAX_ALL_TELLING = 5

        /** A text has many more, so only after its first ones: longer, every character replaced, and empty. */
        const val MAX_TELLING = 3

        /** Bounds the decodings for one place, as every item of a list may have another value there. */
        const val MAX_ALONE = 16
    }
}
