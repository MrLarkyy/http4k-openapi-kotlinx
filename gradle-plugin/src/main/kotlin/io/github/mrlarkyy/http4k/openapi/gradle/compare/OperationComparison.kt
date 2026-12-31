package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Compares the operations of one path: parameters, request body and responses. */
internal class OperationComparison(
    private val collector: ChangeCollector,
    private val schemas: SchemaComparison,
    private val security: SecurityComparison,
    private val servers: ServerComparison,
) {
    private val before = collector.before
    private val after = collector.after
    private var unfollowed = false

    private data class Parameter(
        val node: JsonObject,
        val pointer: String,
    )

    /**
     * Compares the components that no followed `$ref` led to, when some reference to one was not followed: it may lead to
     * any of them.
     */
    fun unreached() {
        if (!unfollowed) return
        unreached("pathItems", ::pathItem)
        unreached("parameters") { old, new, at -> parameters(mapOf(parameter(before, old, at)), mapOf(parameter(after, new, at))) }
        unreached("requestBodies", ::requestBody)
        unreached("responses") { old, new, at -> response(before.dereference(old, at), after.dereference(new, at), at) }
        unreached("mediaTypes") { old, new, at ->
            val oldMedia = before.dereference(old, at)
            val newMedia = after.dereference(new, at)
            Direction.entries.forEach { mediaType(oldMedia, newMedia, it, at) }
        }
    }

    private fun unreached(
        section: String,
        compare: (JsonElement, JsonElement, String) -> Unit,
    ) {
        val current = after.components(section)
        for ((name, old) in before.components(section)) {
            val new = current[name]
            val pointer = "/components/$section/${escaped(name)}"
            if (new == null) {
                if (!before.isReached(old)) collector.breaking(pointer, SchemaComparison.UNREACHED_REMOVED)
            } else if (old != new && !(before.isReached(old) && after.isReached(new))) {
                compare(old, new, pointer)
            }
        }
    }

    fun pathItem(
        old: JsonElement,
        new: JsonElement,
        pointer: String,
    ) {
        val oldItem = before.dereference(old, pointer)
        val newItem = after.dereference(new, pointer)
        if (external(oldItem, newItem, pointer)) return
        if ("servers" in oldItem || "servers" in newItem) {
            servers.compare(listOf(oldItem, before.root), listOf(newItem, after.root), pointer)
        }
        collector.otherMembers(oldItem, newItem, PATH_ITEM_MEMBERS, pointer)
        val oldOperations = before.operations(oldItem, pointer)
        val newOperations = after.operations(newItem, pointer)
        for (method in (oldOperations.keys + newOperations.keys).sorted()) {
            val at = "$pointer/$method"
            val oldOperation = oldOperations[method]
            val newOperation = newOperations[method]
            if (newOperation == null) {
                collector.breaking(at, "operation removed")
            } else if (oldOperation == null) {
                collector.compatible(at, "operation added")
            } else {
                parameters(parameters(before, oldItem, oldOperation, pointer, at), parameters(after, newItem, newOperation, pointer, at))
                requestBody(oldOperation["requestBody"], newOperation["requestBody"], "$at/requestBody")
                responses(oldOperation, newOperation, at)
                security.requirements(oldOperation, newOperation, at)
                if ("servers" in oldOperation || "servers" in newOperation) {
                    val oldLevels = listOf(oldOperation, oldItem, before.root)
                    servers.compare(oldLevels, listOf(newOperation, newItem, after.root), at)
                }
                collector.otherMembers(oldOperation, newOperation, OPERATION_MEMBERS, at)
            }
        }
    }

    /** Parameters by location and name; those of the operation replace those of the path. */
    private fun parameters(
        side: DocumentSide,
        item: JsonObject,
        operation: JsonObject,
        itemPointer: String,
        operationPointer: String,
    ): Map<String, Parameter> {
        val parameters = HashMap<String, Parameter>()
        for ((holder, pointer) in listOf(item to itemPointer, operation to operationPointer)) {
            val list = holder["parameters"] ?: continue
            side.array(list, "$pointer/parameters").forEachIndexed { index, element ->
                parameters += parameter(side, element, "$pointer/parameters/$index")
            }
        }
        return parameters
    }

    /** A parameter with its location and name. */
    private fun parameter(
        side: DocumentSide,
        element: JsonElement,
        at: String,
    ): Pair<String, Parameter> {
        val node = side.dereference(element, at)
        val key =
            if ("\$ref" in node) {
                "referenced by ${node["\$ref"]}"
            } else {
                val location = side.string(node["in"], "$at/in")
                val name = side.string(node["name"], "$at/name")
                // Header names are case insensitive.
                "'${if (location == "header") name.lowercase() else name}' in $location"
            }
        return key to Parameter(node, at)
    }

    private fun parameters(
        old: Map<String, Parameter>,
        new: Map<String, Parameter>,
    ) {
        for (key in (old.keys + new.keys).sorted()) {
            val oldParameter = old[key]
            val newParameter = new[key]
            if (newParameter == null) {
                if (oldParameter != null) collector.breaking(oldParameter.pointer, "parameter $key removed")
            } else if (oldParameter == null) {
                val pointer = newParameter.pointer
                if ("\$ref" in newParameter.node || after.flag(newParameter.node, "required", pointer) == true) {
                    collector.breaking(pointer, "required parameter $key added")
                } else {
                    collector.compatible(pointer, "optional parameter $key added")
                }
            } else {
                parameter(oldParameter, newParameter)
            }
        }
    }

    private fun parameter(
        old: Parameter,
        new: Parameter,
    ) {
        val pointer = new.pointer
        if (external(old.node, new.node, pointer)) return
        requiredness(
            before.flag(old.node, "required", old.pointer) == true,
            after.flag(new.node, "required", pointer) == true,
            "$pointer/required",
        )
        if (style(before, old) != style(after, new)) collector.breaking("$pointer/style", "serialization style changed")
        if (explode(before, old) != explode(after, new)) collector.breaking("$pointer/explode", "explode changed")
        if (before.flag(old.node, "allowEmptyValue", old.pointer) == true &&
            after.flag(new.node, "allowEmptyValue", pointer) != true
        ) {
            collector.breaking("$pointer/allowEmptyValue", "an empty value is no longer allowed")
        }
        if (before.flag(old.node, "allowReserved", old.pointer) == true &&
            after.flag(new.node, "allowReserved", pointer) != true
        ) {
            collector.breaking("$pointer/allowReserved", "unencoded reserved characters are no longer allowed")
        }
        collector.otherMembers(old.node, new.node, PARAMETER_MEMBERS, pointer)
        if (("content" in old.node) != ("content" in new.node)) {
            collector.breaking(pointer, "changed between 'schema' and 'content'")
            return
        }
        schema(old.node, new.node, "schema", Direction.REQUEST, pointer)
        content(old.node, new.node, Direction.REQUEST, pointer)
    }

    private fun style(
        side: DocumentSide,
        parameter: Parameter,
    ): String {
        parameter.node["style"]?.let { return side.string(it, "${parameter.pointer}/style") }
        val location = parameter.node["in"]?.let { side.string(it, "${parameter.pointer}/in") }
        return if (location == "query" || location == "cookie") "form" else "simple"
    }

    private fun explode(
        side: DocumentSide,
        parameter: Parameter,
    ): Boolean = side.flag(parameter.node, "explode", parameter.pointer) ?: (style(side, parameter) == "form")

    private fun requestBody(
        old: JsonElement?,
        new: JsonElement?,
        pointer: String,
    ) {
        val oldBody = old?.let { before.dereference(it, pointer) }
        val newBody = new?.let { after.dereference(it, pointer) }
        if (newBody == null) {
            if (oldBody != null) collector.breaking(pointer, "request body removed")
        } else if (oldBody == null) {
            if ("\$ref" in newBody || after.flag(newBody, "required", pointer) == true) {
                collector.breaking(pointer, "required request body added")
            } else {
                collector.compatible(pointer, "optional request body added")
            }
        } else if (!external(oldBody, newBody, pointer)) {
            requiredness(
                before.flag(oldBody, "required", pointer) == true,
                after.flag(newBody, "required", pointer) == true,
                "$pointer/required",
            )
            content(oldBody, newBody, Direction.REQUEST, pointer)
            collector.otherMembers(oldBody, newBody, REQUEST_BODY_MEMBERS, pointer)
        }
    }

    private fun requiredness(
        old: Boolean,
        new: Boolean,
        pointer: String,
    ) {
        if (new && !old) collector.breaking(pointer, "became required")
        if (old && !new) collector.compatible(pointer, "became optional")
    }

    private fun responses(
        oldOperation: JsonObject,
        newOperation: JsonObject,
        pointer: String,
    ) {
        val old = before.child(oldOperation, "responses", pointer)
        val new = after.child(newOperation, "responses", pointer)
        for (status in (old.keys + new.keys).filterNot { it.startsWith("x-") }.sorted()) {
            val at = "$pointer/responses/${escaped(status)}"
            val oldResponse = old[status]
            val newResponse = new[status]
            if (newResponse == null) {
                if (status.startsWith("2")) {
                    collector.breaking(at, "successful response removed")
                } else {
                    collector.compatible(at, "response removed")
                }
            } else if (oldResponse == null) {
                collector.compatible(at, "response added")
            } else {
                response(before.dereference(oldResponse, at), after.dereference(newResponse, at), at)
            }
        }
    }

    private fun response(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
    ) {
        if (external(old, new, pointer)) return
        content(old, new, Direction.RESPONSE, pointer)
        collector.otherMembers(old, new, RESPONSE_MEMBERS, pointer)
    }

    private fun content(
        oldHolder: JsonObject,
        newHolder: JsonObject,
        direction: Direction,
        pointer: String,
    ) {
        val old = before.child(oldHolder, "content", pointer)
        val new = after.child(newHolder, "content", pointer)
        for (type in (old.keys + new.keys).sorted()) {
            val at = "$pointer/content/${escaped(type)}"
            val oldMedia = old[type]
            val newMedia = new[type]
            if (newMedia == null) {
                collector.breaking(at, "media type removed")
            } else if (oldMedia == null) {
                collector.compatible(at, "media type added")
            } else {
                mediaType(before.dereference(oldMedia, at), after.dereference(newMedia, at), direction, at)
            }
        }
    }

    private fun mediaType(
        old: JsonObject,
        new: JsonObject,
        direction: Direction,
        pointer: String,
    ) {
        if (external(old, new, pointer)) return
        schema(old, new, "schema", direction, pointer)
        // OpenAPI 3.2: the schema of each item of a sequential media type.
        schema(old, new, "itemSchema", direction, pointer)
        for (keyword in ENCODINGS) {
            if (old[keyword] != new[keyword]) {
                collector.breaking("$pointer/$keyword", "'$keyword' changed and cannot be classified")
            } else {
                collector.uncompared(old[keyword], new[keyword], "$pointer/$keyword")
            }
        }
        collector.otherMembers(old, new, MEDIA_TYPE_MEMBERS, pointer)
    }

    private fun schema(
        old: JsonObject,
        new: JsonObject,
        keyword: String,
        direction: Direction,
        pointer: String,
    ) {
        if (keyword !in old && keyword !in new) return
        collector.add(schemas.compare(old[keyword], new[keyword], direction, "$pointer/$keyword"))
    }

    /** A part that another document defines is never opened, so any difference around it counts as breaking. */
    private fun external(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
    ): Boolean {
        val refers = listOf(old, new).any { (it["\$ref"] as? JsonPrimitive)?.isString == true }
        if (refers && old != new) {
            collector.breaking(pointer, "refers outside the document and cannot be compared")
        } else if (refers) {
            unfollowed = true
            schemas.markUnfollowed()
        }
        return refers
    }

    private fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")

    private companion object {
        private val ENCODINGS = listOf("encoding", "itemEncoding", "prefixEncoding")

        // The members of each object that are compared, or that have no meaning for a client. Any other one that
        // differs is reported as not compared.
        private val PATH_ITEM_MEMBERS =
            DocumentSide.METHODS.toSet() + setOf("additionalOperations", "parameters", "servers", "summary", "description", "\$ref")
        private val OPERATION_MEMBERS =
            setOf("parameters", "requestBody", "responses", "security", "servers") +
                setOf("tags", "summary", "description", "externalDocs", "deprecated")
        private val PARAMETER_MEMBERS =
            setOf("name", "in", "required", "style", "explode", "allowEmptyValue", "allowReserved", "schema", "content") +
                setOf("description", "deprecated", "example", "examples")
        private val REQUEST_BODY_MEMBERS = setOf("content", "required", "description")
        private val MEDIA_TYPE_MEMBERS = ENCODINGS.toSet() + setOf("schema", "itemSchema", "example", "examples")
        private val RESPONSE_MEMBERS = setOf("content", "summary", "description")
    }
}
