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
     * The servers that apply [byUrl], the list that [declared] them [at] a place, which is `null` for the default, and
     * whether it holds one URL twice.
     */
    private class Servers(
        val byUrl: Map<String, Server>,
        val declared: List<JsonElement>,
        val at: String?,
        val repeated: Boolean,
    )

    /**
     * The servers of one level of the documents. [oldLevels] and [newLevels] hold that level first and then those it
     * inherits from, the document itself last, each with its pointer.
     */
    fun compare(
        oldLevels: List<Pair<String, JsonObject>>,
        newLevels: List<Pair<String, JsonObject>>,
    ) {
        // The innermost list of either document is the one that makes the servers differ; without any none does.
        val (holder) =
            newLevels.zip(oldLevels).flatMap { it.toList() }.firstOrNull { (_, level) -> "servers" in level } ?: return
        val at = "$holder/servers"
        val was = servers(collector.before, oldLevels)
        val now = servers(collector.after, newLevels)
        // Which of two servers of one URL counts is not defined.
        if ((was.repeated || now.repeated) && was.declared != now.declared) {
            collector.breaking(at, "a server URL is listed twice and the servers changed")
        }
        val before = was.byUrl
        val after = now.byUrl
        for (url in before.keys.sorted()) {
            val old = before.getValue(url)
            val new = after[url]
            if (new != null) {
                collector.uncompared(old.variables, new.variables, (if (new.variables == null) old else new).pointer)
            } else {
                collector.breaking(at, "the server '$url' ${if (was.at == at) "was removed" else "no longer applies"}")
            }
        }
        for (url in (after.keys - before.keys).sorted()) {
            collector.compatible(at, "the server '$url' ${if (now.at == at) "was added" else "now applies"}")
        }
    }

    /** The servers by their URLs, of the first of the [levels] that declares any; without one the URL is `/`. */
    private fun servers(
        side: DocumentSide,
        levels: List<Pair<String, JsonObject>>,
    ): Servers {
        for ((pointer, level) in levels) {
            val at = "$pointer/servers"
            val declared = level["servers"]?.let { side.array(it, at) }.orEmpty()
            if (declared.isEmpty()) continue
            val byUrl =
                declared.withIndex().associate { (index, element) ->
                    val server = side.obj(element, "$at/$index")
                    side.string(server["url"], "$at/$index/url") to Server(server["variables"], "$at/$index/variables")
                }
            return Servers(byUrl, declared, at, byUrl.size < declared.size)
        }
        return Servers(mapOf("/" to Server(null, "/servers/0/variables")), emptyList(), null, false)
    }
}
