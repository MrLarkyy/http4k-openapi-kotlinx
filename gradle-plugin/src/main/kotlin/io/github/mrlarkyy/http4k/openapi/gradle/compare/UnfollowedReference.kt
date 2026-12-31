package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** A reference to [target] at the [pointer] of a document that is not followed: what it leads to is not known. */
internal data class UnfollowedReference(
    val pointer: String,
    val target: String,
) {
    /** An [element] by its [key] in what is at [parent]. Pointers are only written out for the one that is reported. */
    private class Place(
        val parent: Place?,
        val key: String,
        val element: JsonElement,
    ) {
        fun pointer(): String =
            generateSequence(this, Place::parent)
                .toList()
                .dropLast(1)
                .reversed()
                .joinToString("") { "/" + it.key.replace("~", "~0").replace("/", "~1") }
    }

    companion object {
        private const val SCHEMAS = "#/components/schemas/"
        private val UNIONS = listOf("oneOf", "anyOf")

        /** What the specification allows as the name of a component; any other text in its place is a URI. */
        private val COMPONENT_NAME = Regex("[a-zA-Z0-9._-]+")

        /** Which schema these mean depends on the way that led to them. */
        private val DYNAMIC = listOf("\$dynamicRef", "\$recursiveRef")

        /**
         * The first one in [document], in the order of its keys. Looks at every member, also at examples and extensions:
         * a schema can be anywhere that some reference points at.
         */
        fun first(document: DocumentSide): UnfollowedReference? {
            val pending = ArrayDeque<Place>()
            pending.add(Place(null, "", document.root))
            while (pending.isNotEmpty()) {
                val place = pending.removeLast()
                when (val element = place.element) {
                    is JsonArray -> {
                        for (index in element.indices.reversed()) pending.add(Place(place, "$index", element[index]))
                    }

                    is JsonObject -> {
                        val found = of(element, document) ?: scheme(place, element, document)
                        found?.let { (key, target) -> return UnfollowedReference("${place.pointer()}/$key", target) }
                        for (key in element.keys.sortedDescending()) pending.add(Place(place, key, element.getValue(key)))
                    }

                    else -> {}
                }
            }
            return null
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
            place: Place,
            node: JsonObject,
            document: DocumentSide,
        ): Pair<String, String>? {
            val inOperation = place.key in DocumentSide.METHODS || place.parent?.key == "additionalOperations"
            if (place.parent != null && !inOperation) return null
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
