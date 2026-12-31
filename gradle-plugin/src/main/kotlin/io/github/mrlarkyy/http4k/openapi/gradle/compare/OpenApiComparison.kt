package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject

/** Compares a baseline and a current OpenAPI document, from the view of a client written against the baseline. */
internal class OpenApiComparison(
    baseline: JsonObject,
    current: JsonObject,
) {
    private val baseline = ReferenceScopes.qualified(baseline, "baseline")
    private val current = ReferenceScopes.qualified(current, "current")

    /** The changes, ordered by their place in the documents. Paths are matched by their exact template. */
    fun compare(): List<Change> {
        val collector = ChangeCollector(DocumentSide(baseline, "baseline"), DocumentSide(current, "current"))
        val security = SecurityComparison(collector)
        val servers = ServerComparison(collector)
        val schemas = SchemaComparison(baseline, current)
        val operations = OperationComparison(collector, schemas, security, servers)

        val old = collector.before.child(baseline, "paths", "")
        val new = collector.after.child(current, "paths", "")
        val templates = PathTemplates(old.keys.filter { '{' in it && !it.startsWith("x-") })
        for (path in (old.keys + new.keys).filterNot { it.startsWith("x-") }.sorted()) {
            val pointer = pointer(path)
            val oldItem = old[path]
            val newItem = new[path]
            if (newItem == null) {
                collector.breaking(pointer, "path removed")
                continue
            }
            // A concrete path takes requests from the templates that cover it.
            val covering =
                if ('{' in path) {
                    emptyList()
                } else {
                    templates.covering(path).map {
                        OperationComparison.Template(old.getValue(it.template), pointer(it.template), it.arguments)
                    }
                }
            if (oldItem == null) {
                val breaks = collector.breaks { covering.forEach { operations.addedPath(newItem, pointer, it) } }
                if (!breaks) collector.compatible(pointer, "path added")
            } else {
                operations.pathItem(oldItem, newItem, pointer, covering)
            }
        }
        security.schemes()
        servers.compare(listOf(baseline), listOf(current), listOf(""))
        collector.otherMembers(baseline, current, HANDLED, "")
        unfollowed(collector)
        return collector.changes()
    }

    private fun pointer(path: String): String = "/paths/${path.replace("~", "~0").replace("/", "~1")}"

    /**
     * A reference that is not followed can lead to any part of the document, so with one any difference may be breaking,
     * other than one of the [InfoTexts].
     */
    private fun unfollowed(collector: ChangeCollector) {
        if (InfoTexts.without(baseline) == InfoTexts.without(current)) return
        val found =
            DocumentReferences.of(collector.before).unfollowed ?: DocumentReferences.of(collector.after).unfollowed ?: return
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
