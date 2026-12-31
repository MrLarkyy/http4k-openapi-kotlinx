package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject

/** Compares a baseline and a current OpenAPI document, from the view of a client written against the baseline. */
internal class OpenApiComparison(
    baseline: JsonObject,
    current: JsonObject,
) {
    private val baseline = ReferenceScopes.qualified(baseline, "baseline")
    private val current = ReferenceScopes.qualified(current, "current")

    /** The reference that [compare] found and does not follow, if the documents differ and hold one. */
    var unfollowed: UnfollowedReference? = null
        private set

    /** The changes, ordered by their place in the documents. Paths are matched by their exact template. */
    fun compare(): List<Change> {
        val collector = ChangeCollector(DocumentSide(baseline, "baseline"), DocumentSide(current, "current"))
        val security = SecurityComparison(collector)
        val servers = ServerComparison(collector)
        val schemas = SchemaComparison(baseline, current)
        val operations = OperationComparison(collector, schemas, security, servers)

        val old = collector.before.child(baseline, "paths", "")
        val new = collector.after.child(current, "paths", "")
        for (path in (old.keys + new.keys).filterNot { it.startsWith("x-") }.sorted()) {
            val pointer = "/paths/${path.replace("~", "~0").replace("/", "~1")}"
            val oldItem = old[path]
            val newItem = new[path]
            if (newItem == null) {
                collector.breaking(pointer, "path removed")
            } else if (oldItem == null) {
                collector.compatible(pointer, "path added")
            } else {
                operations.pathItem(oldItem, newItem, pointer)
            }
        }
        security.schemes()
        servers.compare(listOf(baseline), listOf(current), listOf(""))
        collector.otherMembers(baseline, current, HANDLED, "")
        unfollowed(collector)
        return collector.changes()
    }

    /** A reference that is not followed can lead to any part of the document, so with one any difference may be breaking. */
    private fun unfollowed(collector: ChangeCollector) {
        if (baseline - "info" == current - "info") return
        val found = UnfollowedReference.first(collector.before) ?: UnfollowedReference.first(collector.after) ?: return
        unfollowed = found
        collector.breaking(
            found.pointer,
            "the documents differ and hold a reference that is not followed, to '${found.target}', so the change cannot be classified",
        )
    }

    private companion object {
        /** Compared here or elsewhere, or without a meaning for a client. */
        private val HANDLED = setOf("openapi", "info", "tags", "externalDocs", "servers", "paths", "components", "security")
    }
}
