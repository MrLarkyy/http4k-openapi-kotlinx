package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Where two documents differ as JSON, whatever the comparison makes of it: every added or removed member, changed
 * primitive and changed array of primitives. Other arrays are compared by index.
 */
internal object DocumentDifferences {
    /** A place in a document, linked to the one around it, so that its pointer is built only when it is written. */
    class Place(
        /** `null` for a member of the document itself. */
        val parent: Place?,
        /** The name or index, not escaped. */
        val name: String,
    ) {
        /** The names from the document down to this place. */
        fun names(): List<String> = generateSequence(this, Place::parent).map(Place::name).toList().asReversed()

        fun pointer(): String = names().joinToString("") { "/" + it.replace("~", "~0").replace("/", "~1") }
    }

    private class Frame(
        val old: JsonElement?,
        val new: JsonElement?,
        val place: Place?,
        val part: ComparedPart,
        val meaningless: Place?,
    )

    /**
     * Calls [found] for each difference, in the order of the sorted names, with the outermost member without a meaning
     * for a client that it is or lies in, if any.
     */
    fun walk(
        old: JsonObject,
        new: JsonObject,
        found: (Place, Place?) -> Unit,
    ) {
        // Not recursive, and no `equals` on a container, which would take quadratic time in the depth.
        val pending = ArrayDeque<Frame>()
        pending.add(Frame(old, new, null, ComparedPart.DOCUMENT, null))
        while (pending.isNotEmpty()) {
            val frame = pending.removeLast()
            val before = frame.old
            val after = frame.new
            val differs =
                when {
                    before is JsonObject && after is JsonObject -> {
                        members(before, after, frame, pending)
                        false
                    }

                    before is JsonArray && after is JsonArray -> {
                        if (primitives(before) && primitives(after)) {
                            before.size != after.size || before.indices.any { before[it] != after[it] }
                        } else {
                            elements(before, after, frame, pending)
                            false
                        }
                    }

                    else -> {
                        before !is JsonPrimitive || after !is JsonPrimitive || before != after
                    }
                }
            if (differs) found(checkNotNull(frame.place), frame.meaningless)
        }
    }

    private fun primitives(array: JsonArray): Boolean = array.all { it is JsonPrimitive }

    /** Pushed from the last to the first, so that they are taken in order. */
    private fun members(
        old: JsonObject,
        new: JsonObject,
        holder: Frame,
        pending: ArrayDeque<Frame>,
    ) {
        for (name in (old.keys + new.keys).sortedDescending()) {
            val place = Place(holder.place, name)
            val meaningless = holder.meaningless ?: place.takeIf { holder.part.isMeaningless(name) }
            pending.add(Frame(old[name], new[name], place, holder.part.member(name), meaningless))
        }
    }

    private fun elements(
        old: JsonArray,
        new: JsonArray,
        holder: Frame,
        pending: ArrayDeque<Frame>,
    ) {
        for (index in maxOf(old.size, new.size) - 1 downTo 0) {
            pending.add(
                Frame(
                    old.getOrNull(index),
                    new.getOrNull(index),
                    Place(holder.place, index.toString()),
                    holder.part.element(),
                    holder.meaningless,
                ),
            )
        }
    }
}
