package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.gradle.api.GradleException
import java.net.URLDecoder

/** Follows the `$ref`s within one document. Any other reference is never opened. */
internal class RefResolver(
    private val root: JsonObject,
    /** Which document this is, for error messages. */
    private val document: String,
) {
    private val resolved = HashMap<String, SchemaShape>()

    fun isLocal(ref: String): Boolean = ref.startsWith("#/")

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

    fun target(ref: String): JsonElement {
        var element: JsonElement = root
        for (token in ref.substring(2).split('/')) {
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
