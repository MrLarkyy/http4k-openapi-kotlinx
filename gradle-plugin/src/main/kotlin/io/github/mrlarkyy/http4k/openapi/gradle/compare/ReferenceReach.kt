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
 * reference at or below an open target leads to is open too, to any depth. A reference of another form than a pointer
 * from the document opens all of it.
 *
 * Nothing at, in or around an open target is known to be without a meaning for a client.
 */
internal class ReferenceReach private constructor(
    /** The target of the first reference that is not followed at all, and so can lead anywhere. */
    val unfollowed: String?,
    /** The open targets by their names from the document; `null` when all of it is open. */
    private val targets: Node<Unit>?,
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

    private class Collector {
        val targets = Node<Unit>()
        var everywhere = false

        /** The targets that are open and not looked at yet. */
        private val pending = ArrayDeque<List<String>>()

        /** The references whose target is known, as long as nothing above them is open. */
        private val known = ArrayList<Pair<DocumentReferences.Place, List<String>>>()

        fun add(
            root: JsonObject,
            references: List<DocumentReferences.Local>,
        ) {
            for (reference in references) {
                val target = target(reference.target, root)
                val part = reference.place.part
                when {
                    target == null -> everywhere = true
                    part in FOLLOWED && part == target.part -> known.add(reference.place to target.names)
                    else -> open(target.names)
                }
            }
        }

        /** Opens what the references at or below an open target lead to. */
        fun spread() {
            if (pending.isEmpty()) return
            val held = Node<MutableList<List<String>>>()
            for ((place, target) in known) {
                val node = held.at(place.names().drop(1))
                node.mark = (node.mark ?: ArrayList()).apply { add(target) }
            }
            while (true) {
                val names = pending.removeLastOrNull() ?: break
                var holder: Node<MutableList<List<String>>>? = held
                for (name in names.dropLast(1)) holder = holder?.members?.get(name)
                // Taken out, so that it is looked at once, however many targets are open around it.
                val below = ArrayDeque(listOfNotNull(holder?.members?.remove(names.last())))
                while (true) {
                    val node = below.removeLastOrNull() ?: break
                    node.mark?.forEach(::open)
                    below.addAll(node.members.values)
                }
            }
        }

        private fun open(names: List<String>) {
            var node = targets
            for (name in names) {
                // What is below an open target is open with it.
                if (node.mark != null) return
                node = node.members.getOrPut(name, ::Node)
            }
            if (node.mark == null) {
                node.mark = Unit
                pending.add(names)
            }
        }

        /** `null` for a reference of another form than a pointer from the document: where it leads is not looked for. */
        private fun target(
            ref: String,
            root: JsonObject,
        ): Target? {
            if (!ref.startsWith("#/")) return null
            val tokens =
                try {
                    ref.substring(2).split('/').map(RefResolver::name)
                } catch (_: IllegalArgumentException) {
                    return null
                }
            val names = ArrayList<String>(tokens.size)
            var part: ComparedPart? = ComparedPart.DOCUMENT
            var element: JsonElement? = root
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
    fun opens(names: List<String>): Boolean {
        var node = targets ?: return true
        for (name in names) {
            if (node.mark != null) return true
            node = node.members[name] ?: return false
        }
        return true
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
        ): ReferenceReach {
            val sides =
                listOf(
                    DocumentSide(ReferenceScopes.qualified(baseline, "baseline"), "baseline"),
                    DocumentSide(ReferenceScopes.qualified(current, "current"), "current"),
                )
            val references = sides.map(DocumentReferences::of)
            val collector = Collector()
            sides.zip(references).forEach { (side, found) -> collector.add(side.root, found.local) }
            collector.spread()
            return ReferenceReach(
                references.firstNotNullOfOrNull { it.unfollowed }?.target,
                collector.targets.takeUnless { collector.everywhere },
            )
        }
    }
}
