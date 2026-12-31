package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.gradle.api.GradleException
import java.net.URLDecoder

/** Follows the `$ref`s within one document. Any other reference is never opened. */
internal class RefResolver(
    private val root: JsonObject,
    /** Which document this is, for error messages. */
    private val document: String,
) {
    private val resolved = HashMap<String, SchemaShape>()

    /** The schemas by their `$anchor`; `null` for a name that two of them declare. */
    private val anchors: Map<String, JsonObject?> by lazy {
        val found = HashMap<String, JsonObject?>()
        val pending = ArrayDeque<JsonElement>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            when (val element = pending.removeLast()) {
                is JsonArray -> {
                    pending.addAll(element)
                }

                is JsonObject -> {
                    pending.addAll(element.values)
                    val name = (element["\$anchor"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                    found[name] = element.takeUnless { name in found }
                }

                else -> {}
            }
        }
        found
    }

    /** Whether [ref] is a fragment alone, so it points into this document. */
    fun isLocal(ref: String): Boolean = ref.startsWith("#")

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

    /** What the local [ref] points at: a JSON pointer, an `$anchor` name, or the whole document for `#` alone. */
    fun target(ref: String): JsonElement {
        val fragment = ref.removePrefix("#")
        if (fragment.isEmpty()) return root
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

    private companion object {
        private const val MAX_QUOTED = 200
    }
}
