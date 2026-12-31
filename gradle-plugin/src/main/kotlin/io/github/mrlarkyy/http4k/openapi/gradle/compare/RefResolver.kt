package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder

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

    /**
     * The document, by an empty name, and its schemas with an `$id`, by that; `null` for an `$id` of two schemas that
     * differ.
     */
    private val resources: Map<String, Resource?> by lazy {
        val whole = Resource(root)
        val found = HashMap<String, Resource?>()
        found[""] = whole
        val pending = ArrayDeque<Place>()

        fun members(
            holder: JsonObject,
            resource: Resource,
        ) {
            for ((key, value) in holder) {
                if (!holdsData(key)) pending.add(Place(value, key in NAME_MAPS, resource))
            }
        }
        members(root, whole)
        while (pending.isNotEmpty()) {
            val (element, named, outer) = pending.removeLast()
            when {
                element is JsonArray -> {
                    element.forEach { pending.add(Place(it, false, outer)) }
                }

                element !is JsonObject -> {}

                named -> {
                    element.values.forEach { pending.add(Place(it, false, outer)) }
                }

                else -> {
                    val id = resourceId(element)
                    val resource = if (id == null) outer else Resource(element)
                    if (id != null) {
                        found[id] = if (id in found) found[id]?.takeIf { it.schema == element } else resource
                    }
                    for (name in ANCHOR_KEYWORDS.mapNotNullTo(HashSet()) { string(element[it]) }) {
                        resource.anchors[name] = element.takeUnless { name in resource.anchors }
                    }
                    members(element, resource)
                }
            }
        }
        found
    }

    /** A [schema] that `$ref`s can name, or the document. */
    private class Resource(
        val schema: JsonObject,
    ) {
        /** The schemas in it by their `$anchor` or `$dynamicAnchor`; `null` for a name that two of them declare. */
        val anchors = HashMap<String, JsonObject?>()
    }

    /** An [element] in a [resource]; [named] marks a map whose keys are names, so none of them is read as a keyword. */
    private data class Place(
        val element: JsonElement,
        val named: Boolean,
        val resource: Resource,
    )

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
        val chain = LinkedHashMap<String, Boolean>()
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
            if (next == null || !isLocal(next) || shape.copy(ref = null, nullable = false) != SchemaShape.ANY) break
            chain[current] = shape.nullable
            current = next
        }
        resolved[current] = shape
        for ((link, nullable) in chain.entries.reversed()) {
            if (nullable) shape = shape.copy(nullable = true)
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
                else -> single(ref, decoded(fragment), resource.anchors)
            }
        } catch (invalid: IllegalArgumentException) {
            fail(ref, "is not a valid URI fragment: ${invalid.message}")
        }
    }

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

        private val ANCHOR_KEYWORDS = listOf("\$anchor", "\$dynamicAnchor")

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
