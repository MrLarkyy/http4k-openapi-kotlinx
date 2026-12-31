package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.Writer
import java.util.TreeMap
import java.util.TreeSet

/**
 * The report file: every change of the comparison and every other difference of the two documents, grouped by class.
 * A difference that no change is at is compatible only when that is known: the comparison skips it as one without a
 * meaning for a client, and no reference can lead to it, see [ReferenceReach]. Equal documents give equal bytes.
 */
internal object ChangeReport {
    /** Left for the headings and the last line below 64 MiB. */
    private const val MAX_BYTES = 64 * 1024 * 1024 - 1024

    /** The sections, the strictest class first. */
    private val SECTIONS =
        listOf(
            ChangeSeverity.BREAKING to "Breaking",
            ChangeSeverity.NOT_COMPARED to "Not compared",
            ChangeSeverity.COMPATIBLE to "Compatible",
        )

    private val STRICTEST_FIRST = SECTIONS.map { it.first }

    /**
     * A difference that no change is at; [around] is a change above or below it that gives it its class, [unfollowed]
     * the reference because of which it has none.
     */
    private class Difference(
        val place: DocumentDifferences.Place,
        val severity: ChangeSeverity,
        val around: Change?,
        val unfollowed: String?,
    ) {
        fun line(): String {
            val message =
                when {
                    around != null -> {
                        "part of the change at ${around.pointer}"
                    }

                    unfollowed != null -> {
                        "differs, not compared, as the reference to '$unfollowed' is not followed"
                    }

                    severity == ChangeSeverity.COMPATIBLE -> {
                        "differs, without a meaning for a client"
                    }

                    else -> {
                        "differs, not judged at this place; see the other lines for an effect on a client"
                    }
                }
            return "${place.pointer()}: $message"
        }
    }

    /** The changes by their places. */
    private class Node {
        // Not a hash map: a document can hold any number of names with one hash code.
        val members = TreeMap<String, Node>()

        /** The strictest change at this place. */
        var here: Change? = null

        /** The strictest change below this place. */
        var below: Change? = null
    }

    fun write(
        file: File,
        changes: List<Change>,
        baseline: JsonObject,
        current: JsonObject,
        maxBytes: Int = MAX_BYTES,
    ) {
        val differences = differences(changes, baseline, current)
        file.bufferedWriter(Charsets.UTF_8).use { writer ->
            if (changes.isEmpty() && differences.isEmpty()) {
                writer.write("No differences\n")
            } else {
                sections(writer, changes, differences, maxBytes)
            }
        }
    }

    private fun sections(
        writer: Writer,
        changes: List<Change>,
        differences: List<Difference>,
        maxBytes: Int,
    ) {
        var size = 0L
        var missing = 0

        // Once a line does not fit, none after it is listed.
        fun list(line: () -> String) {
            if (missing == 0) {
                val text = escaped(line()) + "\n"
                val bytes = text.toByteArray(Charsets.UTF_8).size
                if (size + bytes <= maxBytes) {
                    size += bytes
                    writer.write(text)
                    return
                }
            }
            missing++
        }

        // A line that the comparison gives in two classes, for a schema of a request and of a response, is listed in the
        // stricter one. Not a hash set: any number of pointers can have one hash code.
        val listed = TreeSet<Change>(compareBy(Change::pointer, Change::message))
        for ((severity, title) in SECTIONS) {
            val changed = changes.filter { it.severity == severity && it !in listed }
            listed.addAll(changed)
            val other = differences.filter { it.severity == severity }
            if (severity != SECTIONS.first().first) writer.write("\n")
            writer.write("$title (${changed.size + other.size})\n")
            changed.forEach { change -> list { "${change.pointer}: ${change.message}" } }
            other.forEach { list(it::line) }
        }
        if (missing > 0) writer.write("and $missing more differences not listed here\n")
    }

    private fun differences(
        changes: List<Change>,
        baseline: JsonObject,
        current: JsonObject,
    ): List<Difference> {
        val root = places(changes)
        // Only looked for when the documents differ.
        val reach by lazy { ReferenceReach.of(baseline, current) }

        /**
         * The class of a difference that no change is at. Nothing else calls one compatible, and this does so only when
         * that is known: the comparison skips the member [skipped] that the difference lies in as one without a meaning
         * for a client, it reported no change in that member, no reference of either document leads to that member, into
         * it or to what is around it, and every reference is followed, unless the difference is one of the [InfoTexts].
         * Any other difference is as strict as the change [around] it, or not compared.
         */
        fun judged(
            place: DocumentDifferences.Place,
            names: List<String>,
            skipped: List<String>?,
            entered: Boolean,
            around: Change?,
        ): Difference {
            val unread = skipped != null && !entered && !reach.opens(skipped)
            // A compatible change around says nothing about the rest of what is below it.
            val part = around?.takeIf { !unread && it.severity != ChangeSeverity.COMPATIBLE }
            val unknown = reach.unfollowed?.takeIf { part == null && !InfoTexts.differ(names, baseline, current) }
            val known = unread && unknown == null
            val severity = part?.severity ?: if (known) ChangeSeverity.COMPATIBLE else ChangeSeverity.NOT_COMPARED
            return Difference(place, severity, part, unknown)
        }

        val differences = ArrayList<Difference>()
        DocumentDifferences.walk(baseline, current) { place, skipped ->
            var node: Node? = root
            var above: Change? = null
            val names = place.names()
            val skippedDepth = skipped?.names()?.size
            var entered = false
            names.forEachIndexed { index, name ->
                above = stricter(node?.here, above)
                node = node?.members?.get(name)
                // A change in the skipped member: something led the comparison into it.
                if (index + 1 == skippedDepth && node != null) entered = true
            }
            // A change at the very place has a line of its own.
            if (node?.here == null) {
                val member = skippedDepth?.let(names::take)
                differences.add(judged(place, names, member, entered, stricter(above, node?.below)))
            }
        }
        return differences
    }

    private fun places(changes: List<Change>): Node {
        val root = Node()
        for (change in changes) {
            val names = names(change.pointer) ?: continue
            var node = root
            for (name in names) {
                node.below = stricter(node.below, change)
                node = node.members.getOrPut(name, ::Node)
            }
            node.here = stricter(node.here, change)
        }
        return root
    }

    /** The names that a JSON pointer or a `#/` reference goes through; `null` for a reference of another form. */
    private fun names(pointer: String): List<String>? {
        val tokens =
            when {
                pointer.isEmpty() -> {
                    return emptyList()
                }

                pointer.startsWith("/") -> {
                    pointer.substring(1).split('/')
                }

                pointer.startsWith("#/") -> {
                    pointer.substring(2).split('/').map(::decoded)
                }

                else -> {
                    return null
                }
            }
        return tokens.map { it.replace("~1", "/").replace("~0", "~") }
    }

    // What is appended to a reference is not percent-encoded, so a name such as `100%` is taken as it is.
    private fun decoded(token: String): String =
        try {
            RefResolver.decoded(token)
        } catch (_: IllegalArgumentException) {
            token
        }

    /** [first] when both are equally strict. */
    private fun stricter(
        first: Change?,
        second: Change?,
    ): Change? =
        when {
            first == null -> second
            second == null -> first
            STRICTEST_FIRST.indexOf(second.severity) < STRICTEST_FIRST.indexOf(first.severity) -> second
            else -> first
        }

    /** Keys and values of the documents end up in the report: a control character must not break or hide a line. */
    private fun escaped(line: String): String {
        if (line.none(::isControl)) return line
        return buildString {
            for (character in line) {
                if (isControl(character)) {
                    append("\\u").append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
    }

    private fun isControl(character: Char): Boolean = character.isISOControl() || character == '\u2028' || character == '\u2029'
}
