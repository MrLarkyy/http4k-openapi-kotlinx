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
    fun changes(): List<Change> = changes.distinct().sortedWith(compareBy(Change::pointer, Change::severity, Change::message))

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
        val pending = ArrayDeque<JsonElement>()
        old?.let(pending::add)
        while (pending.isNotEmpty()) {
            when (val element = pending.removeLast()) {
                is JsonArray -> {
                    pending.addAll(element)
                }

                is JsonObject -> {
                    pending.addAll(element.values)
                    // Each target is looked at once per comparison, which also ends recursion.
                    val ref = before.localRef(element)?.takeIf(followed::add) ?: continue
                    val target = before.target(ref)
                    // The other document may have no schema with the `$id` that the `$ref` names.
                    val same = after.localRef(element) != null && target == after.target(ref)
                    if (same) pending.add(target) else notCompared(ref)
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
