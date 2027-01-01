package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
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

    private data class Parameter(
        val node: JsonObject,
        val pointer: String,
        val ignored: List<Map<String, JsonElement>>,
    )

    /** The parameters of an operation [byKey]; [listed] in their order, and [repeated] where one is listed twice. */
    private class Parameters(
        val byKey: Map<String, Parameter>,
        val listed: List<JsonObject>,
        val repeated: String?,
    )

    /**
     * A path item of the baseline at [pointer] whose path template covers a more concrete path; [arguments] holds the
     * segment of that path for each parameter of the template that it names a value for.
     */
    class Template(
        val item: JsonElement,
        val pointer: String,
        val arguments: Map<String, String>,
    )

    /** [covering] are the templates that got the requests of an operation before it was added to this path. */
    fun pathItem(
        old: JsonElement,
        new: JsonElement,
        pointer: String,
        covering: Lazy<List<Template>>,
    ) {
        val (oldItem, newItem) = collector.pathItems(old, new, pointer)
        if (external(oldItem, newItem, pointer)) return
        if ("servers" in oldItem || "servers" in newItem) {
            val levels = listOf(pointer, "")
            servers.compare(levels.zip(listOf(oldItem, before.root)), levels.zip(listOf(newItem, after.root)))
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
                val breaks =
                    collector.breaks {
                        for (template in covering.value) shadowed(template, method, newItem, newOperation, pointer)
                    }
                if (!breaks) collector.compatible(at, "operation added")
            } else {
                val oldParameters = parameters(before, oldItem, oldOperation, pointer, at)
                parameters(oldParameters, parameters(after, newItem, newOperation, pointer, at), at)
                if ("servers" in oldOperation || "servers" in newOperation) {
                    val levels = listOf(at, pointer)
                    operationServers(levels.zip(listOf(oldOperation, oldItem)), levels.zip(listOf(newOperation, newItem)))
                }
                operation(oldOperation, newOperation, at, at)
            }
        }
    }

    /** Compares the operations of a more concrete path that the current document adds with those of a [template]. */
    fun addedPath(
        added: JsonElement,
        pointer: String,
        template: Template,
    ) {
        val (oldItem, newItem) = collector.pathItems(template.item, added, pointer, template.pointer)
        if (external(oldItem, newItem, pointer)) return
        val newOperations = after.operations(newItem, pointer)
        for (method in newOperations.keys.sorted()) {
            shadowed(template, method, newItem, newOperations.getValue(method), pointer)
        }
    }

    private fun shadowed(
        template: Template,
        method: String,
        newItem: JsonObject,
        newOperation: JsonObject,
        pointer: String,
    ) {
        val oldItem = before.pathItem(template.item, template.pointer).merged
        if (external(oldItem, newItem, pointer)) return
        val oldOperation = before.operations(oldItem, template.pointer)[method] ?: return
        val at = "$pointer/$method"
        val baselineAt = "${template.pointer}/$method"
        val oldParameters = parameters(before, oldItem, oldOperation, template.pointer, baselineAt)
        if (oldParameters.byKey.values.any { rejects(it, template.arguments) }) return
        val newParameters = parameters(after, newItem, newOperation, pointer, at)
        collector.covered(at, template.pointer) {
            parameters(withoutPath(oldParameters), withoutPath(newParameters), at)
            val oldLevels = listOf(baselineAt to oldOperation, template.pointer to oldItem)
            val newLevels = listOf(at to newOperation, pointer to newItem)
            if ((oldLevels + newLevels).any { (_, level) -> "servers" in level }) operationServers(oldLevels, newLevels)
            operation(oldOperation, newOperation, at, baselineAt)
        }
    }

    /** The servers of an operation; the levels are the operation and its path item, each with its pointer. */
    private fun operationServers(
        oldLevels: List<Pair<String, JsonObject>>,
        newLevels: List<Pair<String, JsonObject>>,
    ) {
        servers.compare(oldLevels + ("" to before.root), newLevels + ("" to after.root))
    }

    private fun operation(
        oldOperation: JsonObject,
        newOperation: JsonObject,
        at: String,
        baselineAt: String,
    ) {
        requestBody(oldOperation["requestBody"], newOperation["requestBody"], "$at/requestBody", "$baselineAt/requestBody")
        responses(oldOperation, newOperation, at, baselineAt)
        security.requirements(oldOperation, newOperation, at, baselineAt)
        collector.otherMembers(oldOperation, newOperation, OPERATION_MEMBERS, at, baselineAt)
    }

    private fun withoutPath(parameters: Parameters): Parameters {
        val path = JsonPrimitive("path")
        return Parameters(
            parameters.byKey.filterValues { it.node["in"] != path },
            parameters.listed.filter { it["in"] != path },
            parameters.repeated,
        )
    }

    /** Whether the schema of a path parameter of the baseline cannot accept the segment that stands in its place. */
    private fun rejects(
        parameter: Parameter,
        arguments: Map<String, String>,
    ): Boolean {
        val node = parameter.node
        if (node["in"] != JsonPrimitive("path")) return false
        val argument = arguments[(node["name"] as? JsonPrimitive)?.content] ?: return false
        val declared = node["schema"] as? JsonObject ?: return false
        val schema = before.dereference(declared, "${parameter.pointer}/schema")
        val values = schema["enum"] as? JsonArray
        if (values != null && values.none { (it as? JsonPrimitive)?.content == argument }) return true
        if (schema["format"] == JsonPrimitive("uuid") && !UUID.matches(argument)) return true
        val declaredType = schema["type"]
        val types =
            (declaredType as? JsonArray ?: listOfNotNull(declaredType)).mapNotNull { (it as? JsonPrimitive)?.content }
        return types.isNotEmpty() && types.none { accepts(it, argument) }
    }

    private fun accepts(
        type: String,
        argument: String,
    ): Boolean =
        when (type) {
            "integer" -> argument.toBigIntegerOrNull() != null
            "boolean" -> argument.toBooleanStrictOrNull() != null
            "null" -> false
            else -> true
        }

    /** Parameters by location and name; those of the operation replace those of the path. */
    private fun parameters(
        side: DocumentSide,
        item: JsonObject,
        operation: JsonObject,
        itemPointer: String,
        operationPointer: String,
    ): Parameters {
        val parameters = HashMap<String, Parameter>()
        val listed = ArrayList<JsonObject>()
        var repeated: String? = null
        for ((holder, pointer) in listOf(item to itemPointer, operation to operationPointer)) {
            val list = holder["parameters"] ?: continue
            val own = HashSet<String>()
            side.array(list, "$pointer/parameters").forEachIndexed { index, element ->
                val at = "$pointer/parameters/$index"
                val node = side.dereference(element, at)
                listed.add(node)
                val key =
                    if ("\$ref" in node) {
                        "referenced by ${node["\$ref"]}"
                    } else {
                        val location = side.string(node["in"], "$at/in")
                        val name = side.string(node["name"], "$at/name")
                        // Header names are case insensitive.
                        "'${if (location == "header") name.lowercase() else name}' in $location"
                    }
                if (!own.add(key)) repeated = repeated ?: at
                parameters[key] = Parameter(node, at, side.ignoredBeside(element, at))
            }
        }
        return Parameters(parameters, listed, repeated)
    }

    private fun parameters(
        old: Parameters,
        new: Parameters,
        operationPointer: String,
    ) {
        // Which of two entries of one parameter counts is not defined.
        if ((old.repeated != null || new.repeated != null) && old.listed != new.listed) {
            collector.breaking(
                new.repeated ?: old.repeated ?: operationPointer,
                "a parameter is listed twice and the parameters changed",
            )
        }
        for (key in (old.byKey.keys + new.byKey.keys).sorted()) {
            val oldParameter = old.byKey[key]
            val newParameter = new.byKey[key]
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
        collector.ignored(old.ignored, new.ignored, pointer)
        if (external(old.node, new.node, pointer)) return
        requiredness(
            before.flag(old.node, "required", old.pointer) == true,
            after.flag(new.node, "required", pointer) == true,
            member(old, new, "required"),
        )
        if (style(before, old) != style(after, new)) collector.breaking(member(old, new, "style"), "serialization style changed")
        if (explode(before, old) != explode(after, new)) {
            // Written in neither document it follows from the style.
            val keyword = if ("explode" in old.node || "explode" in new.node) "explode" else "style"
            collector.breaking(member(old, new, keyword), "explode changed")
        }
        allowance(old, new, "allowEmptyValue", "an empty value is")
        allowance(old, new, "allowReserved", "unencoded reserved characters are")
        collector.otherMembers(old.node, new.node, PARAMETER_MEMBERS, pointer, old.pointer)
        if (("content" in old.node) != ("content" in new.node)) {
            collector.breaking(pointer, "changed between 'schema' and 'content'")
            return
        }
        schema(old.node, new.node, "schema", Direction.REQUEST, pointer, old.pointer)
        content(old.node, new.node, Direction.REQUEST, pointer, old.pointer)
    }

    /** Where the [keyword] of a parameter is, or where it was; the two documents can list it at different places. */
    private fun member(
        old: Parameter,
        new: Parameter,
        keyword: String,
    ): String = "${if (keyword in new.node) new.pointer else old.pointer}/$keyword"

    private fun allowance(
        old: Parameter,
        new: Parameter,
        keyword: String,
        subject: String,
    ) {
        val was = before.flag(old.node, keyword, old.pointer) == true
        val now = after.flag(new.node, keyword, new.pointer) == true
        if (was && !now) collector.breaking(member(old, new, keyword), "$subject no longer allowed")
        if (now && !was) collector.compatible(member(old, new, keyword), "$subject now allowed")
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
    ): Boolean = side.flag(parameter.node, "explode", parameter.pointer) ?: (style(side, parameter) in EXPLODED_STYLES)

    private fun requestBody(
        old: JsonElement?,
        new: JsonElement?,
        pointer: String,
        baselinePointer: String,
    ) {
        if (old != null && new != null) {
            collector.ignored(before.ignoredBeside(old, baselinePointer), after.ignoredBeside(new, pointer), pointer)
        }
        val oldBody = old?.let { before.dereference(it, baselinePointer) }
        val newBody = new?.let { after.dereference(it, pointer) }
        if (newBody == null) {
            if (oldBody != null) collector.breaking(baselinePointer, "request body removed")
        } else if (oldBody == null) {
            if ("\$ref" in newBody || after.flag(newBody, "required", pointer) == true) {
                collector.breaking(pointer, "required request body added")
            } else {
                collector.compatible(pointer, "optional request body added")
            }
        } else if (!external(oldBody, newBody, pointer)) {
            requiredness(
                before.flag(oldBody, "required", baselinePointer) == true,
                after.flag(newBody, "required", pointer) == true,
                "${if ("required" in newBody) pointer else baselinePointer}/required",
            )
            content(oldBody, newBody, Direction.REQUEST, pointer, baselinePointer)
            collector.otherMembers(oldBody, newBody, REQUEST_BODY_MEMBERS, pointer, baselinePointer)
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
        baselinePointer: String,
    ) {
        val old = before.child(oldOperation, "responses", baselinePointer)
        val new = after.child(newOperation, "responses", pointer)
        for (status in (old.keys + new.keys).filterNot { it.startsWith("x-") }.sorted()) {
            val at = "$pointer/responses/${escaped(status)}"
            val baselineAt = "$baselinePointer/responses/${escaped(status)}"
            val oldResponse = old[status]
            val newResponse = new[status]
            if (newResponse == null) {
                removedResponse(old, new, status, baselineAt, "$pointer/responses")
            } else if (oldResponse == null) {
                // A status that a range or the default of the baseline covered already had a contract.
                val covering = broader(old, status)
                val breaks =
                    covering != null &&
                        collector.breaks {
                            val coveringAt = "$baselinePointer/responses/${escaped(covering)}"
                            val was = before.dereference(old.getValue(covering), coveringAt)
                            val now = after.dereference(newResponse, at)
                            collector.covered(at, coveringAt) { response(was, now, at, coveringAt) }
                        }
                if (!breaks) collector.compatible(at, "response added")
            } else {
                val (was, now) = collector.dereferenced(oldResponse, newResponse, at, baselineAt)
                response(was, now, at, baselineAt)
            }
        }
    }

    /** The response to [status] was removed [at] its place; those that are left are at [newPointer]. */
    private fun removedResponse(
        old: JsonObject,
        new: JsonObject,
        status: String,
        at: String,
        newPointer: String,
    ) {
        if (status.startsWith("2")) {
            collector.breaking(at, "successful response removed")
            return
        }
        val covering = broader(new, status)
        if (covering != null) {
            val coveringAt = "$newPointer/${escaped(covering)}"
            val was = before.dereference(old.getValue(status), at)
            val now = after.dereference(new.getValue(covering), coveringAt)
            val breaks =
                collector.breaks {
                    collector.covered(at, coveringAt, isRemoved = true) { response(was, now, coveringAt, at) }
                }
            if (!breaks) collector.compatible(at, "response removed")
        } else if ((status == "default" || status.startsWith("3")) && old.keys.none { it.startsWith("2") }) {
            collector.breaking(at, "response removed and the baseline declares no other success")
        } else {
            collector.compatible(at, "response removed")
        }
    }

    /** The key of the response that applies to [status] when [responses] does not name it: its range, else the default. */
    private fun broader(
        responses: JsonObject,
        status: String,
    ): String? = listOf("${status.take(1)}XX", "default").firstOrNull { it != status && it in responses }

    private fun response(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
        baselinePointer: String,
    ) {
        if (external(old, new, pointer)) return
        content(old, new, Direction.RESPONSE, pointer, baselinePointer)
        collector.otherMembers(old, new, RESPONSE_MEMBERS, pointer, baselinePointer)
    }

    private fun content(
        oldHolder: JsonObject,
        newHolder: JsonObject,
        direction: Direction,
        pointer: String,
        baselinePointer: String,
    ) {
        val old = before.child(oldHolder, "content", baselinePointer)
        val new = after.child(newHolder, "content", pointer)
        for (type in (old.keys + new.keys).sorted()) {
            val at = "$pointer/content/${escaped(type)}"
            val baselineAt = "$baselinePointer/content/${escaped(type)}"
            val oldMedia = old[type]
            val newMedia = new[type]
            if (newMedia == null) {
                collector.breaking(baselineAt, "media type removed")
            } else if (oldMedia == null) {
                // The most specific entry of the baseline that covered it: without its parameters, else a range.
                val wider = listOf(type.substringBefore(';').trim(), "${type.substringBefore('/')}/*", "*/*")
                val covering = wider.firstOrNull { it in old }
                val breaks =
                    covering != null &&
                        collector.breaks {
                            val coveringAt = "$baselinePointer/content/${escaped(covering)}"
                            val was = before.dereference(old.getValue(covering), coveringAt)
                            val now = after.dereference(newMedia, at)
                            collector.covered(at, coveringAt) { mediaType(was, now, direction, at, coveringAt) }
                        }
                if (!breaks) collector.compatible(at, "media type added")
            } else {
                val (was, now) = collector.dereferenced(oldMedia, newMedia, at, baselineAt)
                mediaType(was, now, direction, at, baselineAt)
            }
        }
    }

    private fun mediaType(
        old: JsonObject,
        new: JsonObject,
        direction: Direction,
        pointer: String,
        baselinePointer: String,
    ) {
        if (external(old, new, pointer)) return
        schema(old, new, "schema", direction, pointer, baselinePointer)
        // OpenAPI 3.2: the schema of each item of a sequential media type.
        schema(old, new, "itemSchema", direction, pointer, baselinePointer)
        for (keyword in ENCODINGS) {
            val at = "${if (keyword in new) pointer else baselinePointer}/$keyword"
            if (old[keyword] != new[keyword]) {
                collector.breaking(at, "'$keyword' changed and cannot be classified")
            } else {
                collector.uncompared(old[keyword], new[keyword], at, ChangeSeverity.BREAKING)
            }
        }
        collector.otherMembers(old, new, MEDIA_TYPE_MEMBERS, pointer, baselinePointer)
    }

    private fun schema(
        old: JsonObject,
        new: JsonObject,
        keyword: String,
        direction: Direction,
        pointer: String,
        baselinePointer: String,
    ) {
        if (keyword !in old && keyword !in new) return
        collector.add(schemas.compare(old[keyword], new[keyword], direction, "$pointer/$keyword", "$baselinePointer/$keyword"))
    }

    /** A part that another document defines is never opened, so any difference around it counts as breaking. */
    private fun external(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
    ): Boolean {
        val refers = listOf(old, new).any { (it["\$ref"] as? JsonPrimitive)?.isString == true }
        if (refers && old != new) collector.breaking(pointer, "refers outside the document and cannot be compared")
        return refers
    }

    private fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")

    private companion object {
        /** The styles for which `explode` is true by default; `cookie` is one of OpenAPI 3.2. */
        private val EXPLODED_STYLES = setOf("form", "cookie")
        private val ENCODINGS = listOf("encoding", "itemEncoding", "prefixEncoding")
        private val UUID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

        // The members of each object that are compared, or that have no meaning for a client. Any other one that
        // differs is reported as not compared.
        private val PATH_ITEM_MEMBERS =
            DocumentSide.METHODS.toSet() + setOf("additionalOperations", "parameters", "servers", "\$ref") +
                ComparedPart.PATH_ITEM.meaningless
        private val OPERATION_MEMBERS =
            setOf("parameters", "requestBody", "responses", "security", "servers") + ComparedPart.OPERATION.meaningless
        private val PARAMETER_MEMBERS =
            setOf("name", "in", "required", "style", "explode", "allowEmptyValue", "allowReserved", "schema", "content") +
                ComparedPart.PARAMETER.meaningless
        private val REQUEST_BODY_MEMBERS = setOf("content", "required") + ComparedPart.REQUEST_BODY.meaningless
        private val MEDIA_TYPE_MEMBERS = ENCODINGS.toSet() + setOf("schema", "itemSchema") + ComparedPart.MEDIA_TYPE.meaningless
        private val RESPONSE_MEMBERS = setOf("content") + ComparedPart.RESPONSE.meaningless
    }
}
