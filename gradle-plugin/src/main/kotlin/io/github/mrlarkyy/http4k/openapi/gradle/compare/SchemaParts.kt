package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException

/**
 * The parts that a schema of one document is composed of: its own keywords, what its `$ref` leads to, each `allOf`
 * member, and its `oneOf` and `anyOf`. The work of all calls is bounded, and more of it fails the comparison.
 */
internal class SchemaParts(
    private val resolver: RefResolver,
) {
    private var steps = 0

    /** What a part says of the values inside the one it applies to. */
    private class Subjects {
        val names = HashSet<String>()

        /** Whether it has a keyword for the properties that it does not name. */
        var isOpen = false

        /** Whether it has a schema for the elements of an array. */
        var hasItems = false
    }

    /**
     * Whether a value inside is a matter of two parts: both name a property or have a schema for `items`, or one of them
     * has a keyword for the properties that it does not name and the other one speaks of properties too. A change of one
     * part then says too little about the values the schema accepts.
     */
    fun overlap(shape: SchemaShape): Boolean {
        if (shape.ref == null && shape.allOf.isEmpty() && shape.oneOf == null && shape.anyOf == null) return false
        val parts = ArrayList<List<SchemaShape>>()
        val own = shape.copy(ref = null, allOf = emptyList(), oneOf = null, anyOf = null)
        if (own.properties.isNotEmpty() || own.required.isNotEmpty() || own.items != null || isOpen(own)) parts.add(listOf(own))
        shape.ref?.let { parts.add(listOf(SchemaShape(ref = it))) }
        shape.allOf.forEach { parts.add(listOf(it)) }
        listOfNotNull(shape.oneOf, shape.anyOf).forEach(parts::add)
        if (parts.size < 2) return false

        val seen = HashSet<String>()
        var hasItems = false
        var hasOpen = false
        var ofProperties = 0
        for (part in parts) {
            val subjects = subjects(part)
            if (subjects.names.any { it in seen } || (hasItems && subjects.hasItems)) return true
            seen.addAll(subjects.names)
            hasItems = hasItems || subjects.hasItems
            hasOpen = hasOpen || subjects.isOpen
            if (subjects.isOpen || subjects.names.isNotEmpty()) ofProperties++
        }
        return hasOpen && ofProperties > 1
    }

    /** Whether an `allOf`, `oneOf` or `anyOf` of the [shape] says something about a property with one of the [names]. */
    fun speakOf(
        shape: SchemaShape,
        names: Set<String>,
    ): Boolean {
        val parts = shape.allOf + shape.oneOf.orEmpty() + shape.anyOf.orEmpty()
        if (names.isEmpty() || parts.isEmpty()) return false
        val subjects = subjects(parts)
        return subjects.isOpen || names.any { it in subjects.names }
    }

    /** What [part] and all its parts speak of. */
    private fun subjects(part: List<SchemaShape>): Subjects {
        val pending = ArrayDeque(part)
        val followed = HashSet<String>()
        val subjects = Subjects()
        while (pending.isNotEmpty()) {
            val shape = pending.removeLast()
            step(1 + shape.properties.size + shape.required.size)
            subjects.names.addAll(shape.properties.keys)
            subjects.names.addAll(shape.required)
            subjects.isOpen = subjects.isOpen || isOpen(shape)
            subjects.hasItems = subjects.hasItems || shape.items != null
            pending.addAll(shape.allOf)
            shape.oneOf?.let(pending::addAll)
            shape.anyOf?.let(pending::addAll)
            val ref = shape.ref ?: continue
            if (resolver.isLocal(ref) && followed.add(ref)) pending.add(resolver.resolve(ref))
        }
        return subjects
    }

    private fun isOpen(shape: SchemaShape): Boolean = shape.additionalProperties != null || shape.written.anyProperties || !shape.isModelled

    private fun step(count: Int) {
        steps += count
        if (steps > MAX_STEPS) {
            throw DocumentException("Cannot compare the OpenAPI documents: their composed schemas need more than $MAX_STEPS steps")
        }
    }

    private companion object {
        private const val MAX_STEPS = 10_000_000
    }
}
