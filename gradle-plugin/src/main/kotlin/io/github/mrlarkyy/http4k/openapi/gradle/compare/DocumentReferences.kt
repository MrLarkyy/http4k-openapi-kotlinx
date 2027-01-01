package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The references of one document: those where OpenAPI gives a reference a meaning, in the order of its keys, and after
 * them those in what a local reference leads to, which can be anywhere, also in an example or an extension. The
 * `operationRef` of a link is one of them, although nothing is compared through a link.
 */
internal class DocumentReferences private constructor(
    /** The first reference that is not followed: what it leads to is not known. */
    val unfollowed: UnfollowedReference?,
    /**
     * The first `operationRef` that does not point into the document. Where it leads is as little known as for
     * [unfollowed], but a link is not compared, so it fails no comparison and is never opened.
     */
    val outside: String?,
    /** Every reference into the document itself. */
    val local: List<Local>,
) {
    /**
     * An [element] by its [key] in what is at [parent]; the key of one without a parent is where its pointers start.
     * Pointers are only written out for the one that is reported.
     */
    class Place(
        val parent: Place?,
        val key: String,
        val element: JsonElement,
        val holder: DocumentMember,
        /**
         * What the comparison reads at this place of the document; `null` in a member that it skips as one without a
         * meaning for a client, and in what only a reference led to.
         */
        val part: ComparedPart?,
    ) {
        /** The start of the pointers, which is empty in the document itself, and the names from there down to this place. */
        fun names(): List<String> = generateSequence(this, Place::parent).map(Place::key).toList().asReversed()

        fun pointer(): String {
            val names = names()
            return names.first() + names.drop(1).joinToString("") { "/" + it.replace("~", "~0").replace("/", "~1") }
        }

        /** The [member] of the object at this place by its [key]. */
        fun member(
            key: String,
            member: JsonElement,
        ): Place = Place(this, key, member, holder.member(key), part?.meaningful(key))

        /** The [element] of the array at this place by its [index]. */
        fun element(
            index: Int,
            element: JsonElement,
        ): Place = Place(this, "$index", element, holder.element(), part?.element())
    }

    /** A reference to [target] in this document, held by the object at [place]. */
    class Local(
        val target: String,
        val place: Place,
    )

    companion object {
        fun of(document: DocumentSide): DocumentReferences {
            val pending = ArrayDeque<Place>()
            pending.add(Place(null, "", document.root, DocumentMember.OBJECT, ComparedPart.DOCUMENT))
            val targets = ArrayDeque<Pair<String, DocumentMember>>()
            val met = HashSet<Pair<String, DocumentMember>>()
            // By identity: the hash code of an object covers everything below it.
            val walked: MutableSet<JsonElement> = Collections.newSetFromMap(IdentityHashMap())
            var unfollowed: UnfollowedReference? = null
            var outside: String? = null
            val local = ArrayList<Local>()
            while (true) {
                val place = pending.removeLastOrNull() ?: nextTarget(targets, document) ?: break
                // A link is only looked at in part, so what else leads to it looks again.
                if (place.holder != DocumentMember.LINK && !walked.add(place.element)) continue
                when (val element = place.element) {
                    is JsonArray -> {
                        for (index in element.indices.reversed()) pending.add(place.element(index, element[index]))
                    }

                    is JsonObject -> {
                        unfollowed = unfollowed ?: UnfollowedReference.at(place, document)
                        val operation = element[DocumentMember.OPERATION_REF].takeIf { place.holder == DocumentMember.LINK }
                        RefResolver.string(operation)?.let { ref ->
                            // Its target is an operation and no link, so it is not looked into as one from here.
                            if (document.isLocal(ref)) local.add(Local(ref, place)) else outside = outside ?: ref
                        }
                        document.localRef(element)?.let { ref ->
                            local.add(Local(ref, place))
                            (ref to place.holder).takeIf(met::add)?.let(targets::add)
                        }
                        for (key in element.keys.sortedDescending()) {
                            if (place.holder.holds(key)) pending.add(place.member(key, element.getValue(key)))
                        }
                    }

                    else -> {}
                }
            }
            return DocumentReferences(unfollowed, outside, local)
        }

        /** The next of the [targets] that exists, with the reference as the start of its pointers. */
        private fun nextTarget(
            targets: ArrayDeque<Pair<String, DocumentMember>>,
            document: DocumentSide,
        ): Place? {
            while (targets.isNotEmpty()) {
                val (ref, holder) = targets.removeFirst()
                val element =
                    try {
                        document.target(ref)
                    } catch (_: DocumentException) {
                        // Without a target there is nothing to look at; where it is compared, the comparison fails.
                        continue
                    }
                return Place(null, if (ref.startsWith("#/")) ref.substring(1) else ref, element, holder, null)
            }
            return null
        }
    }
}
