package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Checks the pointers of reported changes against the two documents as they are written. */
internal object ReportedPointers {
    /**
     * The [changes] whose pointer leads nowhere: in the [baseline] for what was removed, in the [current] document for what
     * was added, and in both of them for any other change. A pointer may lead through a `$ref`.
     */
    fun unresolved(
        baseline: JsonElement,
        current: JsonElement,
        changes: List<Change>,
    ): List<String> =
        changes
            .filter { change ->
                val documents =
                    when {
                        change.message.endsWith(" removed") -> listOf(baseline)
                        change.message.endsWith(" added") -> listOf(current)
                        else -> listOf(baseline, current)
                    }
                documents.none { resolves(it, change.pointer) }
            }.map { "${it.pointer}: ${it.message}" }

    private fun resolves(
        document: JsonElement,
        pointer: String,
    ): Boolean {
        val tokens = pointer.removePrefix("#").split("/").drop(1)
        return tokens.fold(document as JsonElement?) { node, token -> node?.let { child(document, it, token) } } != null
    }

    private fun child(
        document: JsonElement,
        node: JsonElement,
        token: String,
    ): JsonElement? {
        val name = token.replace("~1", "/").replace("~0", "~")
        return when (node) {
            is JsonObject -> node[name] ?: target(document, node)?.let { child(document, it, token) }
            is JsonArray -> name.toIntOrNull()?.let(node::getOrNull)
            is JsonPrimitive -> null
        }
    }

    private fun target(
        document: JsonElement,
        node: JsonObject,
    ): JsonElement? {
        val ref = (node["\$ref"] as? JsonPrimitive)?.content ?: return null
        return ref.removePrefix("#/").split("/").fold(document as JsonElement?) { found, name -> (found as? JsonObject)?.get(name) }
    }
}
