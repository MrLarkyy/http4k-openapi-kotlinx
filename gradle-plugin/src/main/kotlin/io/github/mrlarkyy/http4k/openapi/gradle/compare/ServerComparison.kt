package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Compares where requests are sent: a client keeps using a server URL that the baseline declares. */
internal class ServerComparison(
    private val collector: ChangeCollector,
) {
    /** The [variables] of a server and the [pointer] to them. */
    private class Server(
        val variables: JsonElement?,
        val pointer: String,
    )

    /**
     * The servers of one level of the documents. [old] and [new] hold that level first and then those it inherits from,
     * the document itself last; [pointers] are the places of these levels.
     */
    fun compare(
        old: List<JsonObject>,
        new: List<JsonObject>,
        pointers: List<String>,
    ) {
        val at = "${pointers.first()}/servers"
        val before = servers(collector.before, old, pointers)
        val after = servers(collector.after, new, pointers)
        for (url in before.keys.sorted()) {
            val was = before.getValue(url)
            val now = after[url]
            if (now != null) {
                collector.uncompared(was.variables, now.variables, (if (now.variables == null) was else now).pointer)
            } else {
                collector.breaking(at, "the server '$url' was removed")
            }
        }
        for (url in (after.keys - before.keys).sorted()) collector.compatible(at, "the server '$url' was added")
    }

    /** The servers by their URLs, of the first level that declares any; without one the URL is `/`. */
    private fun servers(
        side: DocumentSide,
        levels: List<JsonObject>,
        pointers: List<String>,
    ): Map<String, Server> {
        for ((level, pointer) in levels.zip(pointers)) {
            val at = "$pointer/servers"
            val declared = level["servers"]?.let { side.array(it, at) }.orEmpty()
            if (declared.isEmpty()) continue
            return declared.withIndex().associate { (index, element) ->
                val server = side.obj(element, "$at/$index")
                side.string(server["url"], "$at/$index/url") to Server(server["variables"], "$at/$index/variables")
            }
        }
        return mapOf("/" to Server(null, "${pointers.first()}/servers/0/variables"))
    }
}
