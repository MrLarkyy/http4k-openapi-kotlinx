package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder
import java.util.IdentityHashMap

/**
 * Follows the `$ref`s within one document, in which [ReferenceScopes] wrote them out. Any other reference is never opened.
 */
internal class RefResolver(
    private val root: JsonObject,
    /** Which document this is, for error messages. */
    private val document: String,
) {
    val dialect: SchemaDialect = SchemaDialect.of(root)
    private val resolved = HashMap<String, SchemaShape>()

    /** The `$id`s that more than one schema declares, equal ones too; complete once [resources] is. */
    private val repeated = HashSet<String>()

    /**
     * The document, by an empty name, and its schemas with an `$id`, by that; `null` for an `$id` of two schemas that
     * differ.
     */
    private val resources: Map<String, Resource?> by lazy {
        val whole = Resource(root, null)
        val found = HashMap<String, Resource?>()
        found[""] = whole
        val pending = ArrayDeque<Place>()

        fun members(
            holder: JsonObject,
            resource: Resource,
            at: DocumentDifferences.Place?,
        ) {
            for ((key, value) in holder) {
                if (!holdsData(key)) pending.add(Place(value, key in NAME_MAPS, resource, DocumentDifferences.Place(at, key)))
            }
        }
        members(root, whole, null)
        while (pending.isNotEmpty()) {
            val (element, named, outer, at) = pending.removeLast()
            when {
                element is JsonArray -> {
                    element.forEachIndexed { index, member ->
                        pending.add(Place(member, false, outer, DocumentDifferences.Place(at, index.toString())))
                    }
                }

                element !is JsonObject -> {}

                named -> {
                    for ((name, member) in element) pending.add(Place(member, false, outer, DocumentDifferences.Place(at, name)))
                }

                else -> {
                    val id = resourceId(element)
                    val resource = if (id == null) outer else Resource(element, at)
                    if (id != null) {
                        if (id in found) repeated.add(id)
                        found[id] = if (id in found) found[id]?.takeIf { it.schema == element } else resource
                    }
                    for (name in ANCHOR_KEYWORDS.mapNotNullTo(HashSet()) { string(element[it]) }) {
                        resource.anchors[name] = Located(element, at).takeUnless { name in resource.anchors }
                    }
                    members(element, resource, at)
                }
            }
        }
        found
    }

    /** A [schema] that `$ref`s can name, or the document, which is at no [place]. */
    private class Resource(
        val schema: JsonObject,
        val place: DocumentDifferences.Place?,
    ) {
        /** The schemas in it by their `$anchor` or `$dynamicAnchor`; `null` for a name that two of them declare. */
        val anchors = HashMap<String, Located?>()
    }

    /** An [element] of the document and the [place] that it is at; the document itself is at none. */
    private class Located(
        val element: JsonElement,
        val place: DocumentDifferences.Place?,
    )

    /**
     * An [element] in a [resource]; [named] marks a map whose keys are names, so none of them is read as a keyword.
     * [at] is where the element is in the document.
     */
    private data class Place(
        val element: JsonElement,
        val named: Boolean,
        val resource: Resource,
        val at: DocumentDifferences.Place,
    )

    /**
     * The [names] from the document down to a place. The last [missing] of them are of nothing that this document has:
     * the other one of the comparison may have it.
     */
    class Reached(
        val names: List<String>,
        val missing: Int,
    )

    /**
     * The `$ref` of an object: whether it is [local], its [target], which is `null` for none or more than one, and
     * whether the object is an [alias], which says nothing beside its `$ref` and so is what it refers to.
     */
    private class Jump(
        val local: Boolean,
        val target: Located?,
        val alias: Boolean,
    )

    /** By identity: the hash code of an object covers everything below it. */
    private val jumps = IdentityHashMap<JsonObject, Jump>()

    /** Whether an object with an `allOf`, `anyOf` or `oneOf` of one branch says nothing beside it. */
    private val wrappers = IdentityHashMap<JsonObject, Boolean>()

    /**
     * Whether [ref] points into this document: it is a fragment, or starts with the `$id` of a schema in it. `#` alone
     * does not count: comparing the whole document as a schema would report every change of it, so that reference is
     * compared by its text.
     */
    fun isLocal(ref: String): Boolean {
        val uri = ref.substringBefore('#')
        return if (uri.isEmpty()) ref.length > 1 else uri in resources
    }

    /** The schema at [ref]; a target that only refers on is followed. */
    fun resolve(ref: String): SchemaShape {
        val chain = LinkedHashMap<String, SchemaShape>()
        var current = ref
        var shape: SchemaShape
        while (true) {
            val known = resolved[current]
            if (known != null) {
                shape = known
                break
            }
            if (current in chain) fail(current, "leads back to itself")
            shape = SchemaShape.of(target(current), dialect)
            val next = shape.ref
            if (next == null || !isLocal(next) || !shape.copy(ref = null, nullable = false).saysNothing) break
            chain[current] = shape
            current = next
        }
        resolved[current] = shape
        for ((link, alias) in chain.entries.reversed()) {
            if (alias.written.way.isNotEmpty()) shape = shape.copy(written = shape.written.within(alias.written.way))
            if (alias.nullable) {
                shape =
                    shape.copy(
                        nullable = true,
                        written = shape.written.besideNull(alias.written.orNull, alias.written.eitherNull),
                    )
            }
            resolved[link] = shape
        }
        return shape
    }

    /** What the local [ref] points at: a schema with an `$id`, or a JSON pointer or an anchor name in one or the document. */
    fun target(ref: String): JsonElement {
        val uri = ref.substringBefore('#')
        val resource = single(ref, uri, resources)
        val fragment = ref.substring(uri.length).removePrefix("#")
        return try {
            when {
                fragment.isEmpty() -> resource.schema
                fragment.startsWith("/") -> pointed(resource.schema, fragment) ?: fail(ref, "has no target")
                else -> single(ref, decoded(fragment), resource.anchors).element
            }
        } catch (invalid: IllegalArgumentException) {
            fail(ref, "is not a valid URI fragment: ${invalid.message}")
        }
    }

    /**
     * Where the [pointer] of a change points, whichever way it is written: as a JSON pointer from the document, or as a
     * local reference, by a pointer, an `$id` or an anchor, with the names that the comparison appended to it. An object
     * with a local `$ref` on the way that lacks the next name stands for its target, and so does one at the end that
     * says nothing beside its `$ref`. An object that says nothing beside an `allOf`, `anyOf` or `oneOf` of one branch
     * stands for that branch in the same way, as it does for the comparison.
     *
     * `null` when the place is not known: no schema, or more than one, has the `$id` or the anchor, a name can be read
     * in two ways, or the references do not end.
     */
    fun place(pointer: String): Reached? {
        if (pointer.isEmpty()) return Reached(emptyList(), 0)
        val hash = pointer.indexOf('#')
        val uri = if (hash < 0) pointer else pointer.substring(0, hash)
        if (pointer.startsWith("/")) {
            // A reference only starts with a slash when an `$id` is written so, and then the pointer can be read as both.
            if (uri in resources) return null
            return reached(Located(root, null), pointer.split('/').drop(1), encoded = false)
        }
        val resource = resources[uri] ?: return null
        val tokens = (if (hash < 0) "" else pointer.substring(hash + 1)).split('/')
        val start = if (tokens.first().isEmpty()) Located(resource.schema, resource.place) else anchor(resource, tokens.first())
        return start?.let { reached(it, tokens.drop(1), encoded = true) }
    }

    /**
     * The place that the [tokens] lead to from [start]. Those of a reference are percent-[encoded], but not what the
     * comparison appended to one, and where the reference ends is not known: a token is read both ways.
     */
    private fun reached(
        start: Located,
        tokens: List<String>,
        encoded: Boolean,
    ): Reached? {
        var element = start.element
        var from = start.place
        val below = ArrayList<String>()
        var taken = 0
        var followed = 0
        while (true) {
            if (taken < tokens.size) {
                val holder = element
                val found = spellings(tokens[taken], encoded).mapNotNull { member(holder, it) }
                if (found.size > 1) return null
                val next = found.firstOrNull()
                if (next != null) {
                    below.add(next.first)
                    element = next.second
                    taken++
                    continue
                }
            }
            val only = onlyBranch(element)
            if (only != null) {
                below.add(only.first)
                below.add("0")
                element = only.second
                continue
            }
            val jump = jump(element)?.takeIf { it.local && (taken < tokens.size || it.alias) } ?: break
            // References that lead back to themselves end here too.
            if (++followed > MAX_FOLLOWED) return null
            val target = jump.target ?: return null
            element = target.element
            from = target.place
            below.clear()
        }
        val missing = tokens.subList(taken, tokens.size).map(::unescaped)
        return Reached(from?.names().orEmpty() + below + missing, missing.size)
    }

    /** Where the `$ref` of [holder] leads; `null` without one. Found once for each object, however many pointers pass it. */
    private fun jump(holder: JsonElement): Jump? {
        if (holder !is JsonObject) return null
        val ref = string(holder["\$ref"]) ?: return null
        return jumps.getOrPut(holder) {
            val local = isLocal(ref)
            Jump(local, if (local) located(ref) else null, saysOnly(holder, "\$ref"))
        }
    }

    /**
     * The only branch of an `allOf`, `anyOf` or `oneOf` beside which [holder] says nothing, so that it is that branch,
     * with the keyword; `null` without one.
     */
    private fun onlyBranch(holder: JsonElement): Pair<String, JsonElement>? {
        if (holder !is JsonObject) return null
        for (keyword in BRANCH_KEYWORDS) {
            val only = (holder[keyword] as? JsonArray)?.singleOrNull() ?: continue
            return (keyword to only).takeIf { wrappers.getOrPut(holder) { saysOnly(holder, keyword) } }
        }
        return null
    }

    /** Whether every other member of [holder] than [keyword] restricts no value. */
    private fun saysOnly(
        holder: JsonObject,
        keyword: String,
    ): Boolean = holder.keys.all { it == keyword || SchemaShape.isAnnotation(it) }

    /**
     * The names from the document down to the target of the local [ref]; `null` when that is not one known place: there
     * is no target, or more than one schema declares the anchor or the `$id`.
     */
    fun targetNames(ref: String): List<String>? {
        val target = located(ref) ?: return null
        val uri = ref.substringBefore('#')
        return if (uri in repeated) null else target.place?.names().orEmpty()
    }

    /** What the local [ref] points at and where that is; `null` when it has no target or more than one. */
    private fun located(ref: String): Located? {
        val uri = ref.substringBefore('#')
        val resource = resources[uri] ?: return null
        val fragment = ref.substring(uri.length).removePrefix("#")
        if (fragment.isEmpty()) return Located(resource.schema, resource.place)
        if (!fragment.startsWith("/")) return anchor(resource, fragment)
        var element: JsonElement = resource.schema
        var place = resource.place
        for (token in fragment.substring(1).split('/')) {
            val (key, child) = named(token)?.let { member(element, it) } ?: return null
            element = child
            place = DocumentDifferences.Place(place, key)
        }
        return Located(element, place)
    }

    private fun anchor(
        resource: Resource,
        token: String,
    ): Located? =
        try {
            resource.anchors[decoded(token)]
        } catch (_: IllegalArgumentException) {
            null
        }

    /** The member of [holder] that [name] stands for, by the name that the comparison gives it. */
    private fun member(
        holder: JsonElement,
        name: String,
    ): Pair<String, JsonElement>? =
        when (holder) {
            is JsonObject -> holder[name]?.let { name to it }

            // An element is named by its index, so `01` is the place of `1`.
            is JsonArray -> name.toIntOrNull()?.let { index -> holder.getOrNull(index)?.let { index.toString() to it } }

            else -> null
        }

    /** What the [token] can name: itself, and, where it may be part of a reference, what it is percent-decoded. */
    private fun spellings(
        token: String,
        encoded: Boolean,
    ): Set<String> = setOfNotNull(unescaped(token), if (encoded) named(token) else null)

    /** [name] of a [token] that may not be validly percent-encoded. */
    private fun named(token: String): String? =
        try {
            name(token)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun unescaped(token: String): String = token.replace("~1", "/").replace("~0", "~")

    private fun <T : Any> single(
        ref: String,
        name: String,
        targets: Map<String, T?>,
    ): T {
        if (name !in targets) fail(ref, "has no target")
        return targets[name] ?: fail(ref, "has more than one target")
    }

    fun fail(
        ref: String,
        reason: String,
    ): Nothing =
        throw DocumentException(
            "Cannot compare the OpenAPI documents: \$ref '${ref.take(MAX_QUOTED)}' in the $document document $reason",
        )

    internal companion object {
        private const val MAX_QUOTED = 200

        /** How many references the pointer of one change is followed through. */
        private const val MAX_FOLLOWED = 200

        private val ANCHOR_KEYWORDS = listOf("\$anchor", "\$dynamicAnchor")

        private val BRANCH_KEYWORDS = listOf("allOf", "anyOf", "oneOf")

        fun string(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** The `$id` of [schema] without its fragment; one that is empty or only a fragment names the resource around it. */
        fun resourceId(schema: JsonObject): String? = string(schema["\$id"])?.substringBefore('#')?.takeUnless { it.isEmpty() }

        /**
         * What the JSON [pointer], as it stands in a `$ref`, points at in [from]; `null` when there is nothing.
         *
         * @throws IllegalArgumentException when it is not validly percent-encoded
         */
        fun pointed(
            from: JsonObject,
            pointer: String,
        ): JsonElement? {
            var element: JsonElement = from
            for (token in pointer.substring(1).split('/')) {
                val name = name(token)
                element =
                    when (val parent = element) {
                        is JsonObject -> parent[name]
                        is JsonArray -> name.toIntOrNull()?.let(parent::getOrNull)
                        else -> null
                    } ?: return null
            }
            return element
        }

        /**
         * The name that the [token] of a JSON pointer stands for, as it stands in a `$ref`.
         *
         * @throws IllegalArgumentException when it is not validly percent-encoded
         */
        fun name(token: String): String = decoded(token).replace("~1", "/").replace("~0", "~")

        /** A `$ref` is a URI, so its fragment may be percent-encoded; a `+` in it stands for itself. */
        fun decoded(token: String): String = URLDecoder.decode(token.replace("+", "%2B"), Charsets.UTF_8)

        /** Members that hold values, or for `links` no schema at all. */
        private val DATA_KEYWORDS = setOf("example", "examples", "default", "enum", "const", "links")

        /** Whether nothing below the member [key] is a schema of the document. */
        fun holdsData(key: String): Boolean = key in DATA_KEYWORDS || key.startsWith("x-")

        /** Members whose value maps names, not keywords, to schemas or other objects. */
        val NAME_MAPS: Set<String> =
            setOf(
                "properties",
                "patternProperties",
                "\$defs",
                "definitions",
                "dependentSchemas",
                "schemas",
                "responses",
                "parameters",
                "requestBodies",
                "headers",
                "callbacks",
                "pathItems",
                "webhooks",
                "content",
                "encoding",
                "securitySchemes",
                "additionalOperations",
                "mediaTypes",
                "dependencies",
            )
    }
}
