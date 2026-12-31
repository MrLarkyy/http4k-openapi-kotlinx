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

    /**
     * Whether a property of one part is also a matter of another one: both name it, or one of them has a keyword for the
     * properties that it does not name. A change of one part then says too little about the values the schema accepts.
     */
    fun overlap(shape: SchemaShape): Boolean {
        if (shape.ref == null && shape.allOf.isEmpty() && shape.oneOf == null && shape.anyOf == null) return false
        val parts = ArrayList<List<SchemaShape>>()
        val own = shape.copy(ref = null, allOf = emptyList(), oneOf = null, anyOf = null)
        if (own.properties.isNotEmpty() || own.required.isNotEmpty() || isOpen(own)) parts.add(listOf(own))
        shape.ref?.let { parts.add(listOf(SchemaShape(ref = it))) }
        shape.allOf.forEach { parts.add(listOf(it)) }
        listOfNotNull(shape.oneOf, shape.anyOf).forEach(parts::add)
        if (parts.size < 2) return false

        val seen = HashSet<String>()
        var openParts = 0
        var named = 0
        var openAndNamed = 0
        for (part in parts) {
            val names = HashSet<String>()
            val isOpen = collect(part, names)
            if (names.any { it in seen }) return true
            seen.addAll(names)
            if (isOpen) openParts++
            if (names.isNotEmpty()) named++
            if (isOpen && names.isNotEmpty()) openAndNamed++
        }
        // An open part and another part with names.
        return openParts > 0 && named > 0 && !(openParts == 1 && named == 1 && openAndNamed == 1)
    }

    /** Adds the [names] of the properties that [part] and all its parts speak of, and says whether one of them is open. */
    private fun collect(
        part: List<SchemaShape>,
        names: MutableSet<String>,
    ): Boolean {
        val pending = ArrayDeque(part)
        val followed = HashSet<String>()
        var isOpen = false
        while (pending.isNotEmpty()) {
            val shape = pending.removeLast()
            step(1 + shape.properties.size + shape.required.size)
            names.addAll(shape.properties.keys)
            names.addAll(shape.required)
            isOpen = isOpen || isOpen(shape)
            pending.addAll(shape.allOf)
            shape.oneOf?.let(pending::addAll)
            shape.anyOf?.let(pending::addAll)
            val ref = shape.ref ?: continue
            if (resolver.isLocal(ref) && followed.add(ref)) pending.add(resolver.resolve(ref))
        }
        return isOpen
    }

    private fun isOpen(shape: SchemaShape): Boolean = shape.additionalProperties != null || !shape.isModelled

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
