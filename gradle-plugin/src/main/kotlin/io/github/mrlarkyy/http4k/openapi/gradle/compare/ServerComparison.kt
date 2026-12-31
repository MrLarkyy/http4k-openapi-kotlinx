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
            val now = after[url]
            if (now != null) {
                collector.uncompared(before.getValue(url).value, now.value, "$at/${now.index}/variables")
            } else {
                collector.breaking(at, "the server '$url' was removed")
            }
        }
        for (url in (after.keys - before.keys).sorted()) collector.compatible(at, "the server '$url' was added")
    }

    /** The variables and the index of each server by its URL; without any declared server the URL is `/`. */
    private fun servers(
        side: DocumentSide,
        holders: List<JsonObject>,
        pointer: String,
    ): Map<String, IndexedValue<JsonElement?>> {
        val declared =
            holders.firstNotNullOfOrNull { holder ->
                holder["servers"]?.let { side.array(it, pointer) }?.takeUnless { it.isEmpty() }
            } ?: return mapOf("/" to IndexedValue(0, null))
        return declared.withIndex().associate { (index, element) ->
            val server = side.obj(element, pointer)
            side.string(server["url"], "$pointer/url") to IndexedValue(index, server["variables"])
        }
    }
}
