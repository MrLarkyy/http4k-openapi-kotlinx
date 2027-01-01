package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Typed access to one of the two compared documents. A value of the wrong shape fails, because reading it as absent
 * could let a broken document pass the comparison.
 */
internal class DocumentSide(
    val root: JsonObject,
    /** Which document this is, for error messages. */
    private val name: String,
) {
    /** A path item with what stands beside its `$ref`s: [merged], the [parts] it came from, and whether two disagree. */
    class PathItem(
        val merged: JsonObject,
        val parts: List<JsonObject>,
        val conflicting: Boolean,
    )

    /** The end of a chain of references, with the reference objects after the first one, outermost first. */
    private class Followed(
        val target: JsonObject,
        val references: List<JsonObject>,
    )

    private val resolver = RefResolver(root, name)
    private val followed = HashMap<String, Followed>()

    fun target(ref: String): JsonElement = resolver.target(ref)

    /** Whether [ref] points into this document. */
    fun isLocal(ref: String): Boolean = resolver.isLocal(ref)

    /** The names down to the target of the local [ref]; `null` when that is not one known place. */
    fun targetNames(ref: String): List<String>? = resolver.targetNames(ref)

    /** Where the [pointer] of a change points in this document; `null` when that is not known. */
    fun place(pointer: String): RefResolver.Reached? = resolver.place(pointer)

    /** The components of one kind, such as `responses`, by their names. */
    fun components(section: String): JsonObject = child(child(root, "components", ""), section, "/components")

    /** The `$ref` of [node] if it points into this document. */
    fun localRef(node: JsonObject): String? =
        (node["\$ref"] as? JsonPrimitive)?.takeIf { it.isString && resolver.isLocal(it.content) }?.content

    /**
     * The object [element] with local `$ref`s followed; any other `$ref` stays in the result. Beside a `$ref` only the
     * summary and the description replace those of the target; OpenAPI ignores the other members.
     */
    fun dereference(
        element: JsonElement,
        pointer: String,
    ): JsonObject {
        val node = obj(element, pointer)
        val ref = localRef(node) ?: return node
        val end = followed.getOrPut(ref) { follow(ref) }
        val overrides = HashMap<String, JsonElement>()
        for (reference in end.references.asReversed() + node) {
            for (key in OVERRIDING) reference[key]?.let { overrides[key] = it }
        }
        return if (overrides.isEmpty()) end.target else JsonObject(end.target + overrides)
    }

    /** The members that OpenAPI ignores beside the local `$ref`s of [element], extensions aside. */
    fun ignoredBeside(
        element: JsonElement,
        pointer: String,
    ): List<Map<String, JsonElement>> {
        val node = obj(element, pointer)
        val ref = localRef(node) ?: return emptyList()
        return (listOf(node) + followed.getOrPut(ref) { follow(ref) }.references)
            .map { reference -> reference.filterKeys { it != "\$ref" && it !in OVERRIDING && !it.startsWith("x-") } }
            .filter { it.isNotEmpty() }
    }

    fun pathItem(
        element: JsonElement,
        pointer: String,
    ): PathItem {
        val node = obj(element, pointer)
        val ref = localRef(node) ?: return PathItem(node, listOf(node), false)
        val end = followed.getOrPut(ref) { follow(ref) }
        val merged = LinkedHashMap<String, JsonElement>(end.target)
        var conflicting = false
        for (reference in end.references.asReversed() + node) {
            for ((key, value) in reference) {
                if (key == "\$ref") continue
                val replaced = merged.put(key, value)
                if (replaced != null && replaced != value && key !in OVERRIDING && !key.startsWith("x-")) conflicting = true
            }
        }
        return PathItem(JsonObject(merged), listOf(node) + end.references + end.target, conflicting)
    }

    fun obj(
        element: JsonElement,
        pointer: String,
    ): JsonObject = element as? JsonObject ?: fail(pointer, "an object")

    /** The object member [key] of [node], empty when absent. */
    fun child(
        node: JsonObject,
        key: String,
        pointer: String,
    ): JsonObject = node[key]?.let { obj(it, "$pointer/$key") } ?: JsonObject(emptyMap())

    fun array(
        element: JsonElement,
        pointer: String,
    ): JsonArray = element as? JsonArray ?: fail(pointer, "an array")

    fun string(
        element: JsonElement?,
        pointer: String,
    ): String = (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail(pointer, "a string")

    /** The boolean member [key] of [node], `null` when absent. */
    fun flag(
        node: JsonObject,
        key: String,
        pointer: String,
    ): Boolean? {
        val value = node[key] ?: return null
        return (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBooleanStrictOrNull()
            ?: fail("$pointer/$key", "a boolean")
    }

    /** The operations of a path item by their pointer below it, those of OpenAPI 3.2 included. */
    fun operations(
        item: JsonObject,
        pointer: String,
    ): Map<String, JsonObject> {
        val operations = HashMap<String, JsonObject>()
        for (method in METHODS) {
            item[method]?.let { operations[method] = obj(it, "$pointer/$method") }
        }
        for ((method, operation) in child(item, "additionalOperations", pointer)) {
            val at = "additionalOperations/${method.replace("~", "~0").replace("/", "~1")}"
            operations[at] = obj(operation, "$pointer/$at")
        }
        return operations
    }

    private fun follow(start: String): Followed {
        val chain = HashSet<String>()
        var ref = start
        val references = ArrayList<JsonObject>()
        while (true) {
            if (!chain.add(ref)) resolver.fail(ref, "leads back to itself")
            val node = obj(resolver.target(ref), ref)
            val next = localRef(node) ?: return Followed(node, references)
            if (node.size > 1) references.add(node)
            ref = next
        }
    }

    private fun fail(
        pointer: String,
        expected: String,
    ): Nothing =
        throw DocumentException(
            "Cannot compare the OpenAPI documents: '${pointer.take(MAX_QUOTED)}' in the $name document is not $expected",
        )

    internal companion object {
        /** The members of a path item that are operations. */
        val METHODS: List<String> = listOf("get", "put", "post", "delete", "options", "head", "patch", "trace", "query")

        private const val MAX_QUOTED = 200

        private val OVERRIDING = listOf("summary", "description")
    }
}
