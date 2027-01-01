package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One thing below an object that can change while the rest stays: a scalar, the presence of a value, the size or the
 * keys of a collection, or the subclass of a polymorphic value. All items of a list and all entries of a map are one
 * place and change together.
 *
 * @property changes the changes to try that replace what is at the place; one that does not fit returns the value as it
 * is.
 * @property finite whether [variants] reach every other value there is.
 * @property combines whether the first change that works may be made together with those of all other leaves.
 * @property readable whether the place is known to be one thing; one that is not may differ only in a part of it.
 * @property fills the changes to try that put a value in a place without one, or one of another subclass, which brings
 * leaves that were not there before; in groups that bring the same ones. Null when the place cannot be filled.
 * @property filled where the value of a fill is, when that is not the place itself.
 * @property type the type of the values that [fills] put there, or of their entries when they are collections, which
 * tells a value inside one of its own type. Null when those entries are collections too, which a fill leaves empty.
 * @property isCollection whether [fills] put a collection there.
 * @property owns whether the leaf answers for a value that [observed] returns; the others belong to another leaf.
 * @property observed the single values that one JSON value at the place shows; none when it has nothing of the kind.
 * @property growth for the size of a collection, further changes that add an entry, to try in turn until a larger size is
 * accepted; without one the size is not settled. Null when no larger size has to be seen.
 */
internal class ExampleLeaf(
    private val path: List<Step>,
    val changes: List<(JsonElement) -> JsonElement> = emptyList(),
    val finite: Boolean = false,
    val combines: Boolean = true,
    private val readable: Boolean = true,
    val fills: List<List<(JsonElement) -> JsonElement>>? = null,
    private val filled: List<Step> = path,
    val type: SerialDescriptor? = null,
    private val isCollection: Boolean = false,
    private val owns: (Any?) -> Boolean = { true },
    val growth: CollectionGrowth? = null,
    private val observed: (JsonElement) -> Collection<Any?> = { if (it is JsonNull) emptyList() else listOf(it) },
) {
    /** All changes to try at the place. */
    val variants: List<(JsonElement) -> JsonElement> = changes + fills.orEmpty().flatten()

    /** The same for the leaves that two values of one type have at the same place, which includes the subclasses on the way. */
    val place: Any = path to filled

    /** Whether this leaf is a part of the value that a fill of [other] puts in its place. */
    fun isInside(other: ExampleLeaf): Boolean = filled.size >= other.filled.size && filled.subList(0, other.filled.size) == other.filled

    /**
     * Whether the fills of this leaf put their values where those of [other] do, which are then samples of one type. The
     * entries of a collection that [other] put in are such a place too.
     */
    fun fillsLike(other: ExampleLeaf): Boolean =
        filled == other.filled || (!isCollection && other.isCollection && filled == other.filled + Step.Each)

    /** [root] with [variant] applied at the place of this leaf. */
    fun change(
        root: JsonElement,
        variant: (JsonElement) -> JsonElement,
    ): JsonElement = replaced(root, 0, variant)

    /** The different values at the place in [decoded] that this leaf answers for. */
    fun seen(decoded: DecodedObjects): Set<Any?> = observe(decoded).filterTo(HashSet()) { it === OMITTED || owns(it) }

    /**
     * Those of the values [seen] in [first] that are nowhere at the place in [second]. None when the place is not
     * [readable] or has nothing in [second], because what replaces a missing value may equal it. A part of a text is
     * only gone when a text of the same length in the same object has another character there, as in a longer one it may
     * just have moved.
     */
    fun gone(
        first: DecodedObjects,
        second: DecodedObjects,
    ): Set<Any?> {
        if (!readable) return emptySet()
        val left = observe(second)
        if (left.all { it === OMITTED }) return emptySet()
        val places = left.filterIsInstance<ScalarTextVariants.Part>().mapTo(HashSet()) { it.place }
        return seen(first).filterTo(HashSet()) {
            it !in left &&
                it !== ScalarTextVariants.UNREADABLE &&
                (it !is ScalarTextVariants.Part || it.place in places)
        }
    }

    /** Whether [second] has a collection at the place that is larger than every one in [first]. */
    fun hasGrown(
        first: DecodedObjects,
        second: DecodedObjects,
    ): Boolean {
        val largest = observe(first).filterIsInstance<Int>().maxOrNull() ?: return false
        return observe(second).any { it is Int && it > largest }
    }

    private fun observe(decoded: DecodedObjects): Set<Any?> {
        val found = HashSet<Any?>()
        collect(decoded.output, decoded.input, 0, 0, found)
        return found
    }

    /**
     * Adds what [value], which was decoded from [input] where that is known, shows at the place. It belongs to the object
     * number [holder].
     */
    private fun collect(
        value: JsonElement,
        input: JsonElement?,
        depth: Int,
        holder: Int,
        found: MutableSet<Any?>,
    ) {
        if (depth == path.size) {
            observed(value).mapTo(found) { if (it is ScalarTextVariants.Part) it.copy(holder = holder) else it }
            return
        }
        when (val step = path[depth]) {
            is Step.Property -> {
                val given = (input as? JsonObject)?.get(step.name)
                val written = (value as? JsonObject ?: return)[step.name]
                // A property that is never encoded with its default is left out when the input gave it that default.
                if (written == null && given != null) found.add(OMITTED)
                collect(written ?: given ?: return, given, depth + 1, holder, found)
            }

            is Step.Subclass -> {
                if (step.matches(value)) collect(value, input, depth + 1, holder, found)
            }

            Step.Each -> {
                if (value is JsonArray) {
                    val items = (input as? JsonArray)?.takeIf { it.size == value.size }
                    // The array of the judged objects comes first.
                    value.forEachIndexed { index, item ->
                        collect(item, items?.get(index), depth + 1, if (depth == 0) index else holder, found)
                    }
                } else if (value is JsonObject) {
                    value.forEach { (key, entry) -> collect(entry, (input as? JsonObject)?.get(key), depth + 1, holder, found) }
                }
            }
        }
    }

    private fun replaced(
        value: JsonElement,
        depth: Int,
        change: (JsonElement) -> JsonElement,
    ): JsonElement {
        if (depth == path.size) return change(value)

        fun next(child: JsonElement): JsonElement = replaced(child, depth + 1, change)

        return when (val step = path[depth]) {
            is Step.Property -> {
                val child = (value as? JsonObject)?.get(step.name) ?: return value
                JsonObject(value + (step.name to next(child)))
            }

            is Step.Subclass -> {
                if (step.matches(value)) next(value) else value
            }

            Step.Each -> {
                when (value) {
                    is JsonArray -> JsonArray(value.map(::next))
                    is JsonObject -> JsonObject(value.mapValues { next(it.value) })
                    else -> value
                }
            }
        }
    }

    /** One step of the way from an object to a leaf. */
    sealed interface Step {
        /** Into the property called [name]. */
        data class Property(
            val name: String,
        ) : Step

        /** Stays at a polymorphic value, but only when its [discriminator] is [serialName]. */
        data class Subclass(
            val discriminator: String,
            val serialName: String,
        ) : Step {
            /** Whether [value] is of this subclass. */
            fun matches(value: JsonElement): Boolean = ((value as? JsonObject)?.get(discriminator) as? JsonPrimitive)?.content == serialName
        }

        /** Into every item of a list or every value of a map. */
        data object Each : Step
    }

    private companion object {
        /** Seen in place of a property that the output leaves out although the input has it. */
        val OMITTED = Any()
    }
}
