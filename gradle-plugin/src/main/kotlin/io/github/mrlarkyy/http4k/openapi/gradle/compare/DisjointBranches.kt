package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * Tells whether a branch of a `oneOf` provably shares no value with any other: no JSON type in common, between objects a
 * required property whose `enum` or `const` values differ, or a `$ref` of its own under a discriminator. Branches are
 * counted by type and value rather than compared pair by pair. [followed] gives a branch with its references joined.
 */
internal class DisjointBranches(
    private val branches: List<SchemaShape>,
    private val discriminated: Boolean,
    private val followed: (SchemaShape) -> SchemaShape,
) {
    private val references by lazy { branches.mapNotNull { it.ref }.groupingBy { it }.eachCount() }
    private val shapes by lazy { branches.map(followed) }

    /** The JSON types of each branch; `null` when they are not known. */
    private val types by lazy { shapes.map(::typesOf) }
    private val typeCounts by lazy {
        types
            .filterNotNull()
            .flatten()
            .groupingBy { it }
            .eachCount()
    }

    /** The values of the required properties of each branch that may be an object, by property. */
    private val tags by lazy { shapes.indices.map { if (types[it]?.contains(OBJECT) == true) tagsOf(shapes[it]) else emptyMap() } }
    private val taggedCounts by lazy { tags.flatMap { it.keys }.groupingBy { it }.eachCount() }
    private val valueCounts by lazy {
        tags
            .flatMap { tag -> tag.flatMap { (name, values) -> values.map { name to it } } }
            .groupingBy { it }
            .eachCount()
    }

    fun isApart(index: Int): Boolean {
        val ref = branches[index].ref
        if (discriminated && ref != null && references[ref] == 1) return true
        val own = types[index]
        return when {
            own == null || types.any { it == null } -> {
                branches.size == 1
            }

            own.any { it != OBJECT && typeCounts.getValue(it) > 1 } -> {
                false
            }

            OBJECT !in own || typeCounts.getValue(OBJECT) == 1 -> {
                true
            }

            else -> {
                tags[index].any { (name, values) ->
                    taggedCounts[name] == typeCounts[OBJECT] && values.all { valueCounts[name to it] == 1 }
                }
            }
        }
    }

    private fun typesOf(shape: SchemaShape): Set<String>? {
        if (shape.never) return emptySet()
        if (shape.ref != null || shape.conflicts.isNotEmpty()) return null
        val named = shape.types ?: shape.values?.mapTo(HashSet(), ::typeOfText) ?: return null
        // Every integer is a number.
        val known = named.mapTo(HashSet()) { if (it == "integer") "number" else it }
        if (shape.nullable) known.add("null")
        return known
    }

    private fun typeOfText(json: String): String =
        when {
            json.startsWith('"') -> "string"
            json.startsWith('{') -> OBJECT
            json.startsWith('[') -> "array"
            json == "true" || json == "false" -> "boolean"
            json == "null" -> "null"
            else -> "number"
        }

    private fun tagsOf(shape: SchemaShape): Map<String, Set<String>> =
        buildMap {
            for (name in shape.required) {
                val property = shape.properties[name]?.let(followed) ?: continue
                val values = property.values
                if (values != null && !property.nullable && property.conflicts.isEmpty()) put(name, values)
            }
        }

    private companion object {
        private const val OBJECT = "object"
    }
}
