package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.gradle.api.GradleException
import java.net.URLDecoder

/**
 * Follows the `$ref`s within one document, whose anchors [AnchorScopes] made unique. Any other reference is never opened.
 */
internal class RefResolver(
    private val root: JsonObject,
    /** Which document this is, for error messages. */
    private val document: String,
) {
    private val resolved = HashMap<String, SchemaShape>()

    /** The schemas by their `$anchor` or `$dynamicAnchor`; `null` for a name that two of them declare. */
    private val anchors: Map<String, JsonObject?> by lazy {
        val found = HashMap<String, JsonObject?>()
        // The flag marks a map whose keys are names, so none of them is read as a keyword.
        val pending = ArrayDeque<Pair<JsonElement, Boolean>>()
        pending.add(root to false)
        while (pending.isNotEmpty()) {
            val (element, named) = pending.removeLast()
            when {
                element is JsonArray -> {
                    element.forEach { pending.add(it to false) }
                }

                element !is JsonObject -> {}

                named -> {
                    element.values.forEach { pending.add(it to false) }
                }

                else -> {
                    for (name in ANCHOR_KEYWORDS.mapNotNullTo(HashSet()) { string(element[it]) }) {
                        found[name] = element.takeUnless { name in found }
                    }
                    for ((key, value) in element) {
                        if (!holdsData(key)) pending.add(value to (key in NAME_MAPS))
                    }
                }
            }
        }
        found
    }

    private fun string(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    /**
     * Whether [ref] is a fragment, so it points into this document. `#` alone does not count: comparing the whole
     * document as a schema would report every change of it, so that reference is compared by its text.
     */
    fun isLocal(ref: String): Boolean = ref.length > 1 && ref.startsWith("#")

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
            shape = SchemaShape.of(target(current))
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

    /** What the local [ref] points at: a JSON pointer or an anchor name. */
    fun target(ref: String): JsonElement {
        val fragment = ref.removePrefix("#")
        if (!fragment.startsWith("/")) return anchored(ref, decoded(ref, fragment))
        var element: JsonElement = root
        for (token in fragment.substring(1).split('/')) {
            val name = decoded(ref, token).replace("~1", "/").replace("~0", "~")
            element =
                when (val parent = element) {
                    is JsonObject -> parent[name]
                    is JsonArray -> name.toIntOrNull()?.let(parent::getOrNull)
                    else -> null
                } ?: fail(ref, "has no target")
        }
        return element
    }

    private fun anchored(
        ref: String,
        name: String,
    ): JsonObject {
        if (name !in anchors) fail(ref, "has no target")
        return anchors[name] ?: fail(ref, "has more than one target")
    }

    /** A `$ref` is a URI, so its fragment may be percent-encoded; a `+` in it stands for itself. */
    private fun decoded(
        ref: String,
        token: String,
    ): String =
        try {
            URLDecoder.decode(token.replace("+", "%2B"), Charsets.UTF_8)
        } catch (invalid: IllegalArgumentException) {
            fail(ref, "is not a valid URI fragment: ${invalid.message}")
        }

    fun fail(
        ref: String,
        reason: String,
    ): Nothing =
        throw GradleException(
            "Cannot compare the OpenAPI documents: \$ref '${ref.take(MAX_QUOTED)}' in the $document document $reason",
        )

    internal companion object {
        private const val MAX_QUOTED = 200

        val ANCHOR_KEYWORDS: List<String> = listOf("\$anchor", "\$dynamicAnchor")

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
            )
    }
}
