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

    /** What the keys of an object are, which decides whether one of them is a keyword without a meaning for a client. */
    private enum class Keys {
        KEYWORDS,
        NAMES,

        /** Names, among which `x-` marks an extension. */
        EXTENSIBLE_NAMES,
        CALLBACKS,
        LINKS,
        LINK,

        /** Inside a value, where no key is a keyword. */
        VALUE,
        ;

        fun meaningless(key: String): Boolean =
            when (this) {
                KEYWORDS, LINK -> key in MEANINGLESS || key.startsWith("x-")
                EXTENSIBLE_NAMES -> key.startsWith("x-")
                NAMES, CALLBACKS, LINKS, VALUE -> false
            }

        fun member(key: String): Keys =
            when (this) {
                KEYWORDS -> keywordMember(key)
                LINK -> if (key == "parameters" || key == "requestBody") VALUE else keywordMember(key)
                NAMES, EXTENSIBLE_NAMES -> KEYWORDS
                CALLBACKS -> EXTENSIBLE_NAMES
                LINKS -> LINK
                VALUE -> VALUE
            }

        private fun keywordMember(keyword: String): Keys =
            when (keyword) {
                "enum", "const" -> VALUE
                "components" -> KEYWORDS
                "paths", "responses" -> EXTENSIBLE_NAMES
                "callbacks" -> CALLBACKS
                "links" -> LINKS
                in NAMED -> NAMES
                else -> KEYWORDS
            }
    }

    private class Frame(
        val old: JsonElement?,
        val new: JsonElement?,
        val place: Place?,
        val keys: Keys,
        val meaningless: Boolean,
    )

    private val MEANINGLESS =
        setOf(
            "info",
            "tags",
            "externalDocs",
            "summary",
            "description",
            "title",
            "deprecated",
            "example",
            "examples",
            "default",
        )

    /** The keywords whose members are named by the author of the document; `security` names schemes in its elements. */
    private val NAMED = RefResolver.NAME_MAPS + setOf("mapping", "scopes", "variables", "dependentRequired", "security")

    /**
     * Calls [found] for each difference, in the order of the sorted names, with whether it is, or lies in, a member
     * without a meaning for a client.
     */
    fun walk(
        old: JsonObject,
        new: JsonObject,
        found: (Place, Boolean) -> Unit,
    ) {
        // Not recursive, and no `equals` on a container, which would take quadratic time in the depth.
        val pending = ArrayDeque<Frame>()
        pending.add(Frame(old, new, null, Keys.KEYWORDS, false))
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
            pending.add(
                Frame(
                    old[name],
                    new[name],
                    Place(holder.place, name),
                    holder.keys.member(name),
                    holder.meaningless || holder.keys.meaningless(name),
                ),
            )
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
                    holder.keys,
                    holder.meaningless,
                ),
            )
        }
    }
}
