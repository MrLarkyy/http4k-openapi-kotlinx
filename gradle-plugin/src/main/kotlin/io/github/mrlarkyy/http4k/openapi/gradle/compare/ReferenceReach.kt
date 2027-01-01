package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.TreeMap

/**
 * What the references of two documents lead to that the comparison does not read there as what it is by its place.
 *
 * The comparison follows a local `$ref` where it opens a path item, a parameter, a request body, a response, a media type,
 * a schema or a security scheme. Its target is known only when the place of the target makes it that same kind of
 * object: then the comparison reads it through the reference as it reads it at its place, and skips the same members.
 * Every other target is open: one in a member that the comparison skips, such as an extension, an example or `info`, one
 * outside the component sections, one that is missing, and one of a reference where the comparison follows none. What a
 * reference at or below an open target leads to is open too, to any depth. A reference by an anchor or an `$id` leads to
 * the place of the schema that declares it. One whose place is not known, as with a name that more than one schema
 * declares, opens all of the document.
 *
 * Below a schema keyword that the comparison does not model, it reads each `$ref` as one to a schema, so a schema is
 * known as its target there too. It does so only when the keyword is equal in both documents, so such a target also
 * counts as unread.
 *
 * Nothing at, in or around an open target is known to be without a meaning for a client.
 *
 * A target is unread when a reference leads to it through which the comparison may not read it at all: one where the
 * comparison follows none, such as in a callback, a header, a link or a webhook, the `operationRef` of a link, and one
 * below a keyword that it does not model. What a reference at or below an unread target leads to is unread too, to any
 * depth. With a reference whose place is not known, all of the document is unread as soon as there is some reference of
 * these kinds.
 *
 * A change at, in or around an unread target that the comparison calls compatible is that only for what it read.
 */
internal class ReferenceReach private constructor(
    /** The target of the first reference that is not followed at all, and so can lead anywhere. */
    val unfollowed: String?,
    /** The open targets by their names from the document; `null` when all of it is open. */
    private val targets: Node<Unit>?,
    /** The unread targets by their names from the document; `null` when all of it is unread. */
    private val unread: Node<Unit>?,
) {
    /** The places of the documents by their names, down to those with a [mark]. */
    private class Node<T> {
        // Not a hash map: a document can hold any number of names with one hash code.
        val members = TreeMap<String, Node<T>>()
        var mark: T? = null

        fun at(names: List<String>): Node<T> = names.fold(this) { node, name -> node.members.getOrPut(name, ::Node) }
    }

    /**
     * Where a reference leads: the [names] from the document down to it, and the [part] that the comparison reads at
     * that place; `null` in a member that it skips, and for a target that is missing.
     */
    private class Target(
        val names: List<String>,
        val part: ComparedPart?,
    )

    /** A reference that gives its target no mark by itself: the [place] that holds it, and the names of its [target]. */
    private class Held(
        val place: DocumentReferences.Place,
        val target: List<String>,
    )

    /** Targets with a mark, which those below them share. */
    private class Marks {
        val targets = Node<Unit>()

        /** The targets that have the mark and are not looked at yet. */
        private val pending = ArrayDeque<List<String>>()

        fun add(names: List<String>) {
            var node = targets
            for (name in names) {
                // What is below a target with the mark has it too.
                if (node.mark != null) return
                node = node.members.getOrPut(name, ::Node)
            }
            if (node.mark == null) {
                node.mark = Unit
                pending.add(names)
            }
        }

        /** Marks what the [references] at or below a target with the mark lead to. */
        fun spread(references: List<Held>) {
            if (pending.isEmpty()) return
            val held = Node<MutableList<List<String>>>()
            for (reference in references) {
                val node = held.at(reference.place.names().drop(1))
                node.mark = (node.mark ?: ArrayList()).apply { add(reference.target) }
            }
            while (true) {
                val names = pending.removeLastOrNull() ?: break
                var holder: Node<MutableList<List<String>>>? = held
                for (name in names.dropLast(1)) holder = holder?.members?.get(name)
                // Taken out, so that it is looked at once, however many targets with the mark are around it.
                val below = ArrayDeque(listOfNotNull(holder?.members?.remove(names.last())))
                while (true) {
                    val node = below.removeLastOrNull() ?: break
                    node.mark?.forEach(::add)
                    below.addAll(node.members.values)
                }
            }
        }
    }

    private class Collector {
        val open = Marks()
        val unread = Marks()

        /** Whether where one of the references leads is not looked for. */
        var everywhere = false

        /** Whether the comparison does not follow one of the references. */
        private var skips = false

        /** The references whose target is known, as long as nothing above them is open. */
        private val known = ArrayList<Held>()

        /** The references that the comparison follows, whose target is read as long as nothing above them is unread. */
        private val read = ArrayList<Held>()

        /** Whether a reference that is not followed, or one below its target, can lead anywhere. */
        val unreadEverywhere: Boolean get() = everywhere && skips

        fun add(
            side: DocumentSide,
            references: List<DocumentReferences.Local>,
        ) {
            for (reference in references) {
                val target = target(reference.target, side)
                // In what only a reference led to no part is known, so nothing there counts as followed.
                val part = reference.place.part
                // The `operationRef` of a link is not read, wherever the link is.
                val followed =
                    reference.place.holder != DocumentMember.LINK &&
                        (part in FOLLOWED || part == ComparedPart.UNMODELLED)
                // Below a keyword that the comparison does not model, it reads every reference as one to a schema.
                val readAs = if (part == ComparedPart.UNMODELLED) ComparedPart.SCHEMA else part
                if (!followed) skips = true
                when {
                    target == null -> everywhere = true
                    followed && target.part == readAs -> known.add(Held(reference.place, target.names))
                    else -> open.add(target.names)
                }
                if (target != null) {
                    if (followed) read.add(Held(reference.place, target.names)) else unread.add(target.names)
                }
                // Read only while the keyword is equal in both documents. Then every change that the comparison reads
                // there is breaking, so calling the target unread as well costs nothing.
                if (part == ComparedPart.UNMODELLED) {
                    skips = true
                    target?.let { unread.add(it.names) }
                }
            }
        }

        /** Marks what the references at or below a target with a mark lead to. */
        fun spread() {
            open.spread(known)
            unread.spread(read)
        }

        /** `null` when where the reference leads is not one known place. */
        private fun target(
            ref: String,
            side: DocumentSide,
        ): Target? {
            // A pointer from the document is taken as it is written, so that a missing target has its names too.
            val tokens =
                if (ref.startsWith("#/")) {
                    try {
                        ref.substring(2).split('/').map(RefResolver::name)
                    } catch (_: IllegalArgumentException) {
                        return null
                    }
                } else {
                    side.targetNames(ref) ?: return null
                }
            val names = ArrayList<String>(tokens.size)
            var part: ComparedPart? = ComparedPart.DOCUMENT
            var element: JsonElement? = side.root
            for (token in tokens) {
                when (val holder = element) {
                    is JsonObject -> {
                        names.add(token)
                        part = part?.meaningful(token)
                        element = holder[token]
                    }

                    is JsonArray -> {
                        val index = token.toIntOrNull()
                        // As the comparison names an element, so that `01` is the place of `1`.
                        names.add(index?.toString() ?: token)
                        part = part?.element()
                        element = index?.let(holder::getOrNull)
                    }

                    else -> {
                        names.add(token)
                        element = null
                    }
                }
            }
            return Target(names, part.takeIf { element != null })
        }
    }

    /** Whether an open target is the member at [names], in it or around it. */
    fun opens(names: List<String>): Boolean = marked(targets, names)

    /**
     * Whether an unread target is the member at [names], in it or around it; for a member whose place is not known,
     * whether anything is unread.
     */
    fun unread(names: List<String>?): Boolean = marked(unread, names ?: emptyList())

    private fun marked(
        marks: Node<Unit>?,
        names: List<String>,
    ): Boolean {
        var node = marks ?: return true
        for (name in names) {
            if (node.mark != null) return true
            node = node.members[name] ?: return false
        }
        // Every node but the first one is a target or has one below it.
        return node.mark != null || node.members.isNotEmpty()
    }

    companion object {
        /** The kinds of object at which the comparison follows a local reference. */
        private val FOLLOWED =
            setOf(
                ComparedPart.PATH_ITEM,
                ComparedPart.PARAMETER,
                ComparedPart.REQUEST_BODY,
                ComparedPart.RESPONSE,
                ComparedPart.MEDIA_TYPE,
                ComparedPart.SCHEMA,
                ComparedPart.SECURITY_SCHEME,
            )

        /** The reach of the references of both documents: what either can lead to is open in both. */
        fun of(
            baseline: JsonObject,
            current: JsonObject,
        ): ReferenceReach =
            of(
                DocumentSide(ReferenceScopes.qualified(baseline, "baseline"), "baseline"),
                DocumentSide(ReferenceScopes.qualified(current, "current"), "current"),
            )

        /** [of] two documents in which [ReferenceScopes] wrote the references out. */
        fun of(
            baseline: DocumentSide,
            current: DocumentSide,
        ): ReferenceReach {
            val sides = listOf(baseline, current)
            val references = sides.map(DocumentReferences::of)
            val collector = Collector()
            sides.zip(references).forEach { (side, found) -> collector.add(side, found.local) }
            collector.spread()
            return ReferenceReach(
                // An `operationRef` to another document is no more followed than a `$ref` to one.
                references.firstNotNullOfOrNull { it.unfollowed }?.target ?: references.firstNotNullOfOrNull { it.outside },
                collector.open.targets.takeUnless { collector.everywhere },
                collector.unread.targets.takeUnless { collector.unreadEverywhere },
            )
        }
    }
}
