package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Compares where requests are sent: a client keeps using a server URL that the baseline declares. */
internal class ServerComparison(
    private val collector: ChangeCollector,
) {
    /**
     * The servers of one level of the documents. [old] and [new] hold that level first and then those it inherits from,
     * the document itself last.
     */
    fun compare(
        old: List<JsonObject>,
        new: List<JsonObject>,
        pointer: String,
    ) {
        val at = "$pointer/servers"
        val before = servers(collector.before, old, at)
        val after = servers(collector.after, new, at)
        for (url in before.keys.sorted()) {
            if (url in after) {
                collector.uncompared(before[url], after[url], "$at/variables")
            } else {
                collector.breaking(at, "the server '$url' was removed")
            }
        }
        for (url in (after.keys - before.keys).sorted()) collector.compatible(at, "the server '$url' was added")
    }

    /** The variables by server URL; without any declared server the URL is `/`. */
    private fun servers(
        side: DocumentSide,
        holders: List<JsonObject>,
        pointer: String,
    ): Map<String, JsonElement?> {
        val declared =
            holders.firstNotNullOfOrNull { holder ->
                holder["servers"]?.let { side.array(it, pointer) }?.takeUnless { it.isEmpty() }
            } ?: return mapOf("/" to null)
        return declared.associate { element ->
            val server = side.obj(element, pointer)
            side.string(server["url"], "$pointer/url") to server["variables"]
        }
    }
}
