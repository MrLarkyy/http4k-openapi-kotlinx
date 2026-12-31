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
        // In this order: a component compared here can hold another reference that is not followed.
        operations.components()
        collector.add(schemas.components(collector.before.components("schemas"), collector.after.components("schemas")))
        security.schemes()
        servers.compare(listOf(baseline), listOf(current), "")
        collector.otherMembers(baseline, current, HANDLED, "")
        return collector.changes()
    }

    private companion object {
        /** Compared here or elsewhere, or without a meaning for a client. */
        private val HANDLED = setOf("openapi", "info", "tags", "externalDocs", "servers", "paths", "components", "security")
    }
}
