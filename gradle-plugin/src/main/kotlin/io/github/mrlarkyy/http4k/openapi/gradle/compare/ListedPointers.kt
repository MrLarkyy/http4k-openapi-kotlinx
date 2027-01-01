package io.github.mrlarkyy.http4k.openapi.gradle.compare

import java.util.TreeMap

/**
 * The pointers that changes are listed with. A pointer that leads to nothing in the documents is listed as the one to the
 * nearest element around its place. That is only how it is written: a change is classed and counted by its own pointer.
 */
internal object ListedPointers {
    /** The name of a component, which says what a change is about, also when a document has no such component. */
    private val COMPONENT = Regex("^#?/components/[^/]+/[^/]+")

    /**
     * The pointer of the [change], which is at [was] in the baseline and at [now] in the current document, or the one to
     * the nearest element of the document that the change is about: the baseline for what was removed, the current one
     * for what was added, and either for the rest, as well as for a component that the one document does not have.
     */
    fun nearest(
        change: Change,
        was: RefResolver.Reached?,
        now: RefResolver.Reached?,
    ): String {
        // Where a place is not known, nothing says that the pointer is wrong.
        val before = shortened(change.pointer, was?.missing ?: 0)
        val after = shortened(change.pointer, now?.missing ?: 0)
        val either = if (before.length > after.length) before else after
        val nearest =
            when {
                change.isRemoval -> before
                change.isAddition -> after
                else -> either
            }
        val component = COMPONENT.find(change.pointer)?.value ?: return nearest
        return listOf(nearest, either).firstOrNull { it.length >= component.length } ?: component
    }

    /** The [changes], where one keeps its own pointer when it would be listed like another one with the nearest. */
    fun distinct(changes: List<Change>): List<Change> {
        if (changes.all { it.listedAt == it.pointer }) return changes
        // Not a hash map: a document can hold any number of names with one hash code.
        val lines = TreeMap<String, Int>()
        for (change in changes) {
            for (pointer in setOf(change.pointer, change.listedAt)) lines.merge(line(pointer, change), 1, Int::plus)
        }
        return changes.map { if (lines[line(it.listedAt, it)] == 1) it else it.copy(listedAt = it.pointer) }
    }

    private fun line(
        pointer: String,
        change: Change,
    ): String = "${pointer.removePrefix("#")}: ${change.message}"

    private fun shortened(
        pointer: String,
        names: Int,
    ): String = (1..names).fold(pointer) { shorter, _ -> shorter.substringBeforeLast('/') }
}
