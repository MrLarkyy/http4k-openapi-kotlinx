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
    private val resolver = RefResolver(root, name)
    private val followed = HashMap<String, JsonObject>()

    fun target(ref: String): JsonElement = resolver.target(ref)

    /** Whether [dereference] followed a `$ref` to this very [element] of the document. */
    fun isReached(element: JsonElement): Boolean = resolver.isReached(element)

    /** The components of one kind, such as `responses`, by their names. */
    fun components(section: String): JsonObject = child(child(root, "components", ""), section, "/components")

    /** The `$ref` of [node] if it points into this document. */
    fun localRef(node: JsonObject): String? =
        (node["\$ref"] as? JsonPrimitive)?.takeIf { it.isString && resolver.isLocal(it.content) }?.content

    /** The object [element] with local `$ref`s followed; any other `$ref` stays in the result. */
    fun dereference(
        element: JsonElement,
        pointer: String,
    ): JsonObject {
        val node = obj(element, pointer)
        val ref = localRef(node) ?: return node
        val target = followed.getOrPut(ref) { follow(ref) }
        return if (node.size == 1) target else JsonObject(target + (node - "\$ref"))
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

    private fun follow(start: String): JsonObject {
        val chain = HashSet<String>()
        var ref = start
        var siblings = JsonObject(emptyMap())
        while (true) {
            if (!chain.add(ref)) resolver.fail(ref, "leads back to itself")
            val node = obj(resolver.follow(ref), ref)
            val next = localRef(node) ?: return if (siblings.isEmpty()) node else JsonObject(node + siblings)
            if (node.size > 1) siblings = JsonObject((node - "\$ref") + siblings)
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
    }
}
