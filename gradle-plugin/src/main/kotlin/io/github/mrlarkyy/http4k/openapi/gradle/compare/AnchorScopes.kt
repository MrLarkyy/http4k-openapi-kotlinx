package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Makes the anchors of a document unique. A schema with an `$id` is a resource of its own: it may declare an anchor that
 * another one declares too, and a `$ref` in it that is only an anchor means the one of that resource.
 */
internal object AnchorScopes {
    /** [document] with every anchor in a schema with an `$id`, and every `$ref` to one, renamed to `<anchor> in <id>`. */
    fun qualified(document: JsonObject): JsonObject = schema(document, "")

    private fun schema(
        schema: JsonObject,
        outer: String,
    ): JsonObject {
        // An `$id` that is empty or only a fragment names the resource around it.
        val id = string(schema["\$id"])?.takeUnless { it.isEmpty() || it.startsWith("#") }
        val scope = if (id == null) outer else " in $id$outer"
        return JsonObject(schema.mapValues { (keyword, value) -> member(keyword, value, scope) })
    }

    /** A `$ref` is percent-decoded when it is followed and an anchor is not, so only the `$ref` gets [scope] encoded. */
    private fun member(
        keyword: String,
        value: JsonElement,
        scope: String,
    ): JsonElement {
        val text = string(value)
        return when {
            RefResolver.holdsData(keyword) -> value
            text == null -> nested(value, keyword in RefResolver.NAME_MAPS, scope)
            scope.isEmpty() -> value
            keyword in RefResolver.ANCHOR_KEYWORDS -> JsonPrimitive(text + scope)
            keyword == "\$ref" && isAnchor(text) -> JsonPrimitive(text + scope.replace("%", "%25"))
            else -> value
        }
    }

    /** [named] marks a map whose keys are names, so none of them is read as a keyword. */
    private fun nested(
        element: JsonElement,
        named: Boolean,
        scope: String,
    ): JsonElement =
        when {
            element is JsonArray -> JsonArray(element.map { nested(it, false, scope) })
            element !is JsonObject -> element
            named -> JsonObject(element.mapValues { nested(it.value, false, scope) })
            else -> schema(element, scope)
        }

    private fun isAnchor(ref: String): Boolean = ref.length > 1 && ref.startsWith("#") && !ref.startsWith("#/")

    private fun string(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
}
