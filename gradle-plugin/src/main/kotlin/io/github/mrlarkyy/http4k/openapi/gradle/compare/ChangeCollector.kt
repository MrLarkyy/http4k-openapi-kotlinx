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
    private val followed = HashSet<Pair<String, ChangeSeverity>>()
    private var broken = 0

    /** Whether [uncompared] found a breaking difference behind a reference. */
    private var brokenTarget = false

    /** Runs [comparison] and says whether it found a breaking change, also one that was listed before. */
    fun breaks(comparison: () -> Unit): Boolean {
        val from = broken
        comparison()
        return broken > from
    }

    /**
     * The targets of the two forms of one object, which may be references. A member beside a `$ref` that OpenAPI
     * ignores is breaking when it differs, because a client may read it.
     */
    fun dereferenced(
        old: JsonElement,
        new: JsonElement,
        pointer: String,
    ): Pair<JsonObject, JsonObject> {
        ignored(before.ignoredBeside(old, pointer), after.ignoredBeside(new, pointer), pointer)
        return before.dereference(old, pointer) to after.dereference(new, pointer)
    }

    /** Reports that the members which OpenAPI ignores beside a `$ref` differ. */
    fun ignored(
        old: List<Map<String, JsonElement>>,
        new: List<Map<String, JsonElement>>,
        pointer: String,
    ) {
        if (old != new) breaking(pointer, "a member beside '\$ref' that OpenAPI ignores changed")
    }

    /** [dereferenced] for path items, which take the members beside their `$ref` too, as long as none conflicts. */
    fun pathItems(
        old: JsonElement,
        new: JsonElement,
        pointer: String,
    ): Pair<JsonObject, JsonObject> {
        val was = before.pathItem(old, pointer)
        val now = after.pathItem(new, pointer)
        if ((was.conflicting || now.conflicting) && was.parts != now.parts) {
            breaking(pointer, "a path item and a member beside its '\$ref' conflict")
        }
        return was.merged to now.merged
    }

    /** Ordered by place, so that equal documents give the same report whatever their key order is. */
    fun changes(): List<Change> {
        // Duplicates are found by order, not in a hash set: a document can hold any number of names with one hash code.
        val sorted = changes.sortedWith(compareBy(Change::pointer, Change::severity, Change::message, Change::reason))
        return sorted.filterIndexed { index, change -> index == 0 || change != sorted[index - 1] }
    }

    fun add(found: SchemaChanges) {
        changes.addAll(found.listed)
        if (found.breaks) broken++
    }

    fun breaking(
        pointer: String,
        message: String,
    ) {
        changes.add(Change(ChangeSeverity.BREAKING, pointer, message))
        broken++
    }

    fun compatible(
        pointer: String,
        message: String,
    ) {
        changes.add(Change(ChangeSeverity.COMPATIBLE, pointer, message))
    }

    /**
     * Reports that a part which is not compared differs, in itself or in what it refers to, with [severity]:
     * [ChangeSeverity.BREAKING] for a part whose change cannot be classified and must fail.
     */
    fun uncompared(
        old: JsonElement?,
        new: JsonElement?,
        pointer: String,
        severity: ChangeSeverity = ChangeSeverity.NOT_COMPARED,
    ) {
        if (old != new) {
            notCompared(pointer, severity)
            return
        }
        val pending = ArrayDeque<Pair<JsonElement, DocumentMember>>()
        val name = pointer.substringAfterLast('/')
        if (old != null && DocumentMember.OBJECT.holds(name)) pending.add(old to DocumentMember.OBJECT.member(name))
        while (pending.isNotEmpty()) {
            val (element, holder) = pending.removeLast()
            when (element) {
                is JsonArray -> {
                    element.forEach { pending.add(it to holder.element()) }
                }

                is JsonObject -> {
                    for ((key, value) in element) {
                        if (holder.holds(key)) pending.add(value to holder.member(key))
                    }
                    // Each target is looked at once per comparison, which also ends recursion.
                    val oldRef = before.localRef(element)
                    val newRef = after.localRef(element)
                    val ref = oldRef ?: newRef ?: continue
                    if (!followed.add(ref to severity)) {
                        // Which targets differ is not remembered, so after one that does no other counts as unchanged.
                        if (severity == ChangeSeverity.BREAKING && brokenTarget) broken++
                        continue
                    }
                    // One of the documents may have no schema with the `$id` that the `$ref` names.
                    val target = if (oldRef == null || newRef == null) null else before.target(ref)
                    if (target != null && target == after.target(ref)) {
                        pending.add(target to holder)
                    } else {
                        notCompared(ref, severity)
                        brokenTarget = brokenTarget || severity == ChangeSeverity.BREAKING
                    }
                }

                else -> {}
            }
        }
    }

    /**
     * [uncompared] for every member of two objects that is not in [handled] and is no extension. The [new] one is at
     * [pointer], the [old] one at [baselinePointer].
     */
    fun otherMembers(
        old: JsonObject,
        new: JsonObject,
        handled: Set<String>,
        pointer: String,
        baselinePointer: String = pointer,
    ) {
        for (name in (old.keys + new.keys).sorted()) {
            if (name in handled || name.startsWith("x-")) continue
            val holder = if (name in new) pointer else baselinePointer
            uncompared(old[name], new[name], "$holder/${name.replace("~", "~0").replace("/", "~1")}")
        }
    }

    private fun notCompared(
        pointer: String,
        severity: ChangeSeverity,
    ) {
        val message = if (severity == ChangeSeverity.BREAKING) "changed and cannot be classified" else "changed, not compared"
        changes.add(Change(severity, pointer, message))
        if (severity == ChangeSeverity.BREAKING) broken++
    }
}
