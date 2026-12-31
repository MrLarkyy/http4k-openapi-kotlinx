package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** A reference to [target] at the [pointer] of a document that is not followed: what it leads to is not known. */
internal data class UnfollowedReference(
    val pointer: String,
    val target: String,
) {
    companion object {
        private const val SCHEMAS = "#/components/schemas/"
        private val UNIONS = listOf("oneOf", "anyOf")

        /** What the specification allows as the name of a component; any other text in its place is a URI. */
        private val COMPONENT_NAME = Regex("[a-zA-Z0-9._-]+")

        /** Which schema these mean depends on the way that led to them. */
        private val DYNAMIC = listOf("\$dynamicRef", "\$recursiveRef")

        /** The one that the object at [place] in [document] itself holds. */
        fun at(
            place: DocumentReferences.Place,
            document: DocumentSide,
        ): UnfollowedReference? {
            val node = place.element as? JsonObject ?: return null
            val found = of(node, document) ?: scheme(place, node, document)
            return found?.let { (key, target) -> UnfollowedReference("${place.pointer()}/$key", target) }
        }

        /** The keyword and the target of a reference that [node] itself holds. */
        private fun of(
            node: JsonObject,
            document: DocumentSide,
        ): Pair<String, String>? {
            val ref = RefResolver.string(node["\$ref"])
            if (ref != null && document.localRef(node) == null) return "\$ref" to ref
            for (keyword in DYNAMIC) RefResolver.string(node[keyword])?.let { return keyword to it }
            return subtype(node)?.let { "discriminator" to it }
        }

        /** A security scheme that the document or operation at [place] names by a URI instead of its name (OpenAPI 3.2). */
        private fun scheme(
            place: DocumentReferences.Place,
            node: JsonObject,
            document: DocumentSide,
        ): Pair<String, String>? {
            val inOperation = place.key in DocumentSide.METHODS || place.parent?.key == "additionalOperations"
            if (place.element !== document.root && !inOperation) return null
            val names = (node["security"] as? JsonArray).orEmpty().flatMap { (it as? JsonObject).orEmpty().keys }
            val uri = names.firstOrNull { !COMPONENT_NAME.matches(it) && it !in document.components("securitySchemes") }
            return uri?.let { "security" to it }
        }

        /**
         * What the discriminator of [schema] leads to besides the branches of its union, which are compared: a schema that
         * `mapping` or `defaultMapping` names, or without a union every schema that refers to this one.
         */
        private fun subtype(schema: JsonObject): String? {
            val discriminator = schema["discriminator"] as? JsonObject ?: return null
            val property = RefResolver.string(discriminator["propertyName"])
            val mapping = discriminator["mapping"] as? JsonObject
            // Without either it is a schema itself, of a property called `discriminator`.
            if (property == null && mapping == null) return null
            val branches = UNIONS.flatMap { schema[it] as? JsonArray ?: emptyList() }
            if (branches.isEmpty()) return property.orEmpty()
            val refs = branches.mapNotNullTo(HashSet()) { RefResolver.string((it as? JsonObject)?.get("\$ref")) }
            val mapped = (mapping?.values.orEmpty() + discriminator["defaultMapping"]).mapNotNull(RefResolver::string)
            return mapped.firstOrNull { it !in refs && SCHEMAS + it !in refs }
        }
    }
}
