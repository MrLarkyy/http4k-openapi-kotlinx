package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject

/**
 * The changes of a comparison as they are reported: each one once, in the class that holds for every way to its place.
 *
 * The comparison gives a change wherever it reads a place, so it gives one twice that it reads twice: in two classes for
 * a schema that a request and a response use, and at two pointers for a schema that references name in more than one
 * way, by a pointer that may be percent-encoded, an `$id`, an anchor or a schema that only refers on. The changes with
 * one message at one place are reported once, in the strictest class of them and with one of their pointers as it is
 * written: the one that names the place itself where there is one. A change that is written from where an operation
 * uses a shared parameter, request body or response stays one for each such use that it breaks most.
 *
 * A change that the comparison calls compatible is that only for what it read. It is not compared when a reference that
 * the comparison does not read leads to its place, into it or to what is around it, see [ReferenceReach], and when a
 * reference is not followed at all; its message then says so.
 *
 * Neither step makes a change less strict, so a comparison has a breaking change after them exactly when it had one.
 */
internal object ReportedChanges {
    private val STRICTEST_FIRST = listOf(ChangeSeverity.BREAKING, ChangeSeverity.NOT_COMPARED, ChangeSeverity.COMPATIBLE)

    private const val UNREAD = "not compared, as a reference that the comparison does not read leads here"
    private const val UNKNOWN = "not compared, as the documents hold references that the comparison does not read"

    /** How the place of a change is known, the best way first. */
    private enum class Known {
        /** The current document has all of it. */
        CURRENT,

        /** Only the baseline has all of it: it was removed. */
        BASELINE,

        /** Neither has all of it; the one that has more of it says where it is. */
        PARTLY,

        /** Not at all, so the pointer stands as it is written. */
        WRITTEN,
    }

    /**
     * A [change], the [index] of which keeps the order, with the [place] that it is at in the documents, which is
     * [known] in one of several ways. [use] is its pointer when that leads there from where the document uses the place,
     * and `null` when it is a reference to the place. [unread] says why it is not compared although the comparison calls
     * it compatible, and is `null` for any other change. [listedAt] is the pointer to list it with.
     */
    private class Placed(
        val change: Change,
        val index: Int,
        val known: Known,
        val place: String,
        val use: String?,
        val unread: String?,
        val listedAt: String,
    ) {
        val severity: ChangeSeverity = if (unread == null) change.severity else ChangeSeverity.NOT_COMPARED

        /** Whether the pointer is the place itself and not another way to it. */
        val isDirect: Boolean = known != Known.WRITTEN && (change.pointer == place || change.pointer == "#$place")
    }

    private val SAME_PLACE_AND_MESSAGE = compareBy<Placed>({ it.known }, { it.place }, { it.change.message })

    /** A change that is breaking by itself comes before one that needs a [Change.reason] for it. */
    private val STRICTEST =
        compareBy<Placed>({ STRICTEST_FIRST.indexOf(it.severity) }, { it.change.reason != null }, { it.index })

    /** The [changes] that a comparison of [baseline] and [current] found, in their order. */
    fun of(
        changes: List<Change>,
        baseline: JsonObject,
        current: JsonObject,
    ): List<Change> {
        if (changes.isEmpty()) return changes
        val before = DocumentSide(ReferenceScopes.qualified(baseline, "baseline"), "baseline")
        val after = DocumentSide(ReferenceScopes.qualified(current, "current"), "current")
        // Only looked for when a change is compatible.
        val reach by lazy { ReferenceReach.of(before, after) }
        val placed =
            changes.mapIndexed { index, change ->
                val was = before.place(change.pointer)
                val now = after.place(change.pointer)
                val unread = if (change.severity == ChangeSeverity.COMPATIBLE) unread(reach, was, now) else null
                placed(change, index, was, now, unread)
            }
        // Equal ones are found by order, not in a hash map: a document can hold any number of names with one hash code.
        val sorted = placed.sortedWith(SAME_PLACE_AND_MESSAGE.thenBy { it.use })
        val reported = arrayOfNulls<Change>(placed.size)
        var from = 0
        while (from < sorted.size) {
            var to = from + 1
            while (to < sorted.size && SAME_PLACE_AND_MESSAGE.compare(sorted[from], sorted[to]) == 0) to++
            once(sorted.subList(from, to), reported)
            from = to
        }
        return ListedPointers.distinct(reported.filterNotNull())
    }

    /**
     * Puts those to report of the changes with one message at one place, which are ordered by their [Placed.use], into
     * [reported]. A reference to the place stands for every use of it, so with one there is one change to report;
     * without one there is one for each use, because each use is another operation that the change reaches. A use that the
     * change breaks less is left out: at one place a change has one class.
     */
    private fun once(
        same: List<Placed>,
        reported: Array<Change?>,
    ) {
        if (same.any { it.use == null }) {
            merged(same, reported)
            return
        }
        val strictest = same.minWith(STRICTEST).severity
        val uses = same.filter { it.severity == strictest }
        var from = 0
        while (from < uses.size) {
            var to = from + 1
            while (to < uses.size && uses[to].use == uses[from].use) to++
            merged(uses.subList(from, to), reported)
            from = to
        }
    }

    /** Puts the one change that stands for the [same] ones into [reported], where the one whose pointer it has was. */
    private fun merged(
        same: List<Placed>,
        reported: Array<Change?>,
    ) {
        val strictest = same.minWith(STRICTEST)
        val named = same.filter { it.isDirect }.minWithOrNull(STRICTEST) ?: strictest
        val reason = strictest.unread ?: strictest.change.reason
        val message = strictest.change.message + reason?.let { "; $it" }.orEmpty()
        reported[named.index] = Change(strictest.severity, named.change.pointer, message, listedAt = named.listedAt)
    }

    /**
     * Why a change that the comparison calls compatible is not compared, or `null` when the comparison read every way to
     * its place, which is at [was] in the baseline and at [now] in the current document. A place that is not known in
     * one of them can be any.
     */
    private fun unread(
        reach: ReferenceReach,
        was: RefResolver.Reached?,
        now: RefResolver.Reached?,
    ): String? {
        reach.unfollowed?.let { return "not compared, as the reference to '$it' is not followed" }
        if ((was == null || now == null) && reach.unread(null)) return UNKNOWN
        return UNREAD.takeIf { listOfNotNull(was, now).any { reach.unread(it.names) } }
    }

    private fun placed(
        change: Change,
        index: Int,
        was: RefResolver.Reached?,
        now: RefResolver.Reached?,
        unread: String?,
    ): Placed {
        // The comparison writes a pointer for the current document, and for the baseline what that one has no more.
        val (known, place) =
            when {
                now != null && now.missing == 0 -> Known.CURRENT to now
                was != null && was.missing == 0 -> Known.BASELINE to was
                else -> Known.PARTLY to listOfNotNull(now, was).minByOrNull { it.missing }
            }
        val use = change.pointer.takeIf { it.isEmpty() || it.startsWith("/") }
        val listedAt = ListedPointers.nearest(change, was, now)
        return if (place == null) {
            Placed(change, index, Known.WRITTEN, change.pointer, use, unread, listedAt)
        } else {
            Placed(change, index, known, pointer(place), use, unread, listedAt)
        }
    }

    private fun pointer(place: RefResolver.Reached): String =
        place.names.joinToString("") { "/" + it.replace("~", "~0").replace("/", "~1") }
}
