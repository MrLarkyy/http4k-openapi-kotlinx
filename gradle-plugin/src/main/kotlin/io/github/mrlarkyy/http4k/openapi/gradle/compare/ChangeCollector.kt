package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The changes found between the documents [before] and [after]. */
internal class ChangeCollector(
    val before: DocumentSide,
    val after: DocumentSide,
) {
    private val changes = ArrayList<Change>()
    private val followed = HashSet<String>()

    /** Ordered by place, so that equal documents give the same report whatever their key order is. */
    fun changes(): List<Change> {
        // Duplicates are found by order, not in a hash set: a document can hold any number of names with one hash code.
        val sorted = changes.sortedWith(compareBy(Change::pointer, Change::severity, Change::message))
        return sorted.filterIndexed { index, change -> index == 0 || change != sorted[index - 1] }
    }

    fun add(found: List<Change>) {
        changes.addAll(found)
    }

    fun breaking(
        pointer: String,
        message: String,
    ) {
        changes.add(Change(ChangeSeverity.BREAKING, pointer, message))
    }

    fun compatible(
        pointer: String,
        message: String,
    ) {
        changes.add(Change(ChangeSeverity.COMPATIBLE, pointer, message))
    }

    /** Reports that a part which is not compared differs, in itself or in what it refers to. */
    fun uncompared(
        old: JsonElement?,
        new: JsonElement?,
        pointer: String,
    ) {
        if (old != new) {
            notCompared(pointer)
            return
        }
        val pending = ArrayDeque<Pair<JsonElement, ReferenceHolder>>()
        val name = pointer.substringAfterLast('/')
        if (old != null && ReferenceHolder.OBJECT.holds(name)) pending.add(old to ReferenceHolder.OBJECT.member(name))
        while (pending.isNotEmpty()) {
            val (element, holder) = pending.removeLast()
            when (element) {
                is JsonArray -> {
                    element.forEach { pending.add(it to ReferenceHolder.OBJECT) }
                }

                is JsonObject -> {
                    for ((key, value) in element) {
                        if (holder.holds(key)) pending.add(value to holder.member(key))
                    }
                    if (!holder.holds("\$ref")) continue
                    // Each target is looked at once per comparison, which also ends recursion.
                    val oldRef = before.localRef(element)
                    val newRef = after.localRef(element)
                    val ref = (oldRef ?: newRef)?.takeIf(followed::add) ?: continue
                    // One of the documents may have no schema with the `$id` that the `$ref` names.
                    val target = if (oldRef == null || newRef == null) null else before.target(ref)
                    if (target != null && target == after.target(ref)) pending.add(target to holder) else notCompared(ref)
                }

                else -> {}
            }
        }
    }

    /** [uncompared] for every member of two objects that is not in [handled] and is no extension. */
    fun otherMembers(
        old: JsonObject,
        new: JsonObject,
        handled: Set<String>,
        pointer: String,
    ) {
        for (name in (old.keys + new.keys).sorted()) {
            if (name in handled || name.startsWith("x-")) continue
            uncompared(old[name], new[name], "$pointer/${name.replace("~", "~0").replace("/", "~1")}")
        }
    }

    private fun notCompared(pointer: String) {
        changes.add(Change(ChangeSeverity.NOT_COMPARED, pointer, "changed, not compared"))
    }
}
