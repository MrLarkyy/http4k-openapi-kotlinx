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

        val ofProperties: Boolean get() = isOpen || names.isNotEmpty()
    }

    /**
     * Whether a value inside is a matter of two parts: both name a property or have a schema for `items`, or one of them
     * has a keyword for the properties that it does not name and the other one speaks of properties too. A change of one
     * part then says too little about the values the schema accepts.
     */
    fun overlap(shape: SchemaShape): Boolean {
        if (!isComposed(shape)) return false
        val parts = ArrayList<List<SchemaShape>>()
        val own = own(shape)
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
            if (subjects.ofProperties) ofProperties++
        }
        return hasOpen && ofProperties > 1
    }

    /**
     * Whether a part of [new], of the document that [after] is for, speaks of a value inside that another part of [old]
     * spoke of and this one did not. Comparing each part with what it was before then takes the value for a new one.
     */
    fun moved(
        old: SchemaShape,
        new: SchemaShape,
        after: SchemaParts,
    ): Boolean {
        if (!isComposed(old) && !isComposed(new)) return false
        // The reference that only one of them has is replaced by its target, and the result compared, later.
        if ((old.ref == null) != (new.ref == null)) return false
        val was = ArrayList<Subjects>()
        val now = ArrayList<Subjects>()

        fun part(
            before: List<SchemaShape>,
            current: List<SchemaShape>,
        ) {
            was.add(subjects(before))
            now.add(after.subjects(current))
        }

        part(listOf(own(old)), listOf(own(new)))
        part(listOfNotNull(old.ref?.let { SchemaShape(ref = it) }), listOfNotNull(new.ref?.let { SchemaShape(ref = it) }))
        val members = BranchMatches(old.allOf, new.allOf, pairsInline = true)
        members.origins.forEachIndexed { index, origin -> part(listOfNotNull(origin?.let(old.allOf::get)), listOf(new.allOf[index])) }
        members.removed.forEach { part(listOf(old.allOf[it]), emptyList()) }
        val unions = listOf(old.oneOf.orEmpty() to new.oneOf.orEmpty(), old.anyOf.orEmpty() to new.anyOf.orEmpty())
        unions.forEach { (before, current) -> part(before, current) }

        val names = was.flatMapTo(HashSet()) { it.names }
        val open = was.count { it.isOpen }
        val ofProperties = was.count { it.ofProperties }
        val withItems = was.count { it.hasItems }
        return was.indices.any { index ->
            val part = was[index]
            now[index].gains(
                part,
                names,
                isOpen = open > if (part.isOpen) 1 else 0,
                ofProperties = ofProperties > if (part.ofProperties) 1 else 0,
                hasItems = withItems > if (part.hasItems) 1 else 0,
            )
        } || (!isSelected(old, new) && unions.any { (before, current) -> movedInUnion(before, current, after) })
    }

    /** Whether a `discriminator` tells which branch a value is for, so that one branch says nothing of another's values. */
    private fun isSelected(
        old: SchemaShape,
        new: SchemaShape,
    ): Boolean = old.discriminator != null && new.discriminator != null

    /** Whether a branch of a union now speaks of what a removed one did; that two of them do so at once is common. */
    private fun movedInUnion(
        old: List<SchemaShape>,
        new: List<SchemaShape>,
        after: SchemaParts,
    ): Boolean {
        val matches = BranchMatches(old, new, pairsInline = false)
        if (matches.removed.isEmpty()) return false
        val removed = subjects(matches.removed.map(old::get))
        return matches.origins.withIndex().any { (index, origin) ->
            origin != null &&
                after.subjects(listOf(new[index])).gains(
                    subjects(listOf(old[origin])),
                    removed.names,
                    removed.isOpen,
                    removed.ofProperties,
                    removed.hasItems,
                )
        }
    }

    /** Whether these subjects have one that [was] lacks and others had, which spoke of [names] and the rest. */
    private fun Subjects.gains(
        was: Subjects,
        names: Set<String>,
        isOpen: Boolean,
        ofProperties: Boolean,
        hasItems: Boolean,
    ): Boolean {
        val gained = this.names.filter { it !in was.names }
        return gained.any { it in names } || (isOpen && gained.isNotEmpty()) ||
            (ofProperties && this.isOpen && !was.isOpen) || (hasItems && this.hasItems && !was.hasItems)
    }

    /**
     * Whether leaving the [shape] out can take a property away: it, a schema below it or one that they refer to declares
     * one, or cannot be read.
     */
    fun mayDeclareProperties(shape: SchemaShape): Boolean {
        val pending = ArrayDeque(listOf(shape))
        val followed = HashSet<String>()
        while (pending.isNotEmpty()) {
            val next = pending.removeLast()
            step(1)
            if (next.properties.isNotEmpty() || !next.isModelled) return true
            pending.addAll(next.allOf)
            next.oneOf?.let(pending::addAll)
            next.anyOf?.let(pending::addAll)
            next.items?.let(pending::add)
            next.additionalProperties?.let(pending::add)
            val ref = next.ref ?: continue
            if (!resolver.isLocal(ref)) return true
            if (followed.add(ref)) pending.add(resolver.resolve(ref))
        }
        return false
    }

    private fun isComposed(shape: SchemaShape): Boolean =
        shape.ref != null || shape.allOf.isNotEmpty() || shape.oneOf != null || shape.anyOf != null

    /** What the [shape] says without its other parts. */
    private fun own(shape: SchemaShape): SchemaShape = shape.copy(ref = null, allOf = emptyList(), oneOf = null, anyOf = null)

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
