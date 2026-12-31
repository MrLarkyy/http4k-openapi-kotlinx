package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Compares schemas of a baseline and a current document. One instance serves one pair of documents: a referenced schema
 * is compared, and its changes reported, once per direction.
 */
internal class SchemaComparison(
    baseline: JsonObject,
    current: JsonObject,
) {
    private val before = RefResolver(baseline, "baseline")
    private val after = RefResolver(current, "current")
    private val queue = ArrayDeque<Refs>()
    private val queued = HashSet<Refs>()
    private val changes = ArrayList<Change>()
    private var comparisons = 0
    private var unfollowed = false

    /** Which schema of the baseline was compared with which current ones; by identity, since equal ones are not the same. */
    private val compared = Direction.entries.associateWith { IdentityHashMap<JsonElement, MutableSet<JsonElement>>() }

    /** The changes between two schemas and everything they refer to that was not compared before. */
    fun compare(
        baseline: JsonElement?,
        current: JsonElement?,
        direction: Direction,
        pointer: String,
    ): List<Change> {
        changes.clear()
        Comparison(direction, pointer).compare(SchemaShape.of(baseline), SchemaShape.of(current))
        while (queue.isNotEmpty()) {
            val refs = queue.removeFirst()
            markCompared(before.target(refs.baseline), after.target(refs.current), refs.direction)
            Comparison(refs.direction, place(refs.current)).compare(before.resolve(refs.baseline), after.resolve(refs.current))
        }
        return changes.toList()
    }

    /** Notes that a reference in both documents was not followed, so what it leads to was not compared. */
    fun markUnfollowed() {
        unfollowed = true
    }

    /** Whether the two schemas were not compared with each other in this [direction] before; from now on they are. */
    private fun markCompared(
        baseline: JsonElement,
        current: JsonElement,
        direction: Direction,
    ): Boolean =
        compared
            .getValue(direction)
            .getOrPut(baseline) { Collections.newSetFromMap(IdentityHashMap()) }
            .add(current)

    /**
     * The changes of the component schemas of the two documents, [baseline] and [current], that were not compared with the
     * one of the same name before. Only when some reference was not followed: it may lead to any of them, for a request or
     * a response.
     */
    fun components(
        baseline: JsonObject,
        current: JsonObject,
    ): List<Change> {
        if (!unfollowed) return emptyList()
        val found = ArrayList<Change>()
        for (name in baseline.keys.sorted()) {
            val old = baseline.getValue(name)
            val new = current[name]
            val pointer = "#/components/schemas/${escaped(name)}"
            if (new == null) {
                found.add(Change(ChangeSeverity.BREAKING, pointer, COMPONENT_REMOVED))
            } else if (old != new) {
                Direction.entries.filter { markCompared(old, new, it) }.forEach { found.addAll(compare(old, new, it, pointer)) }
            }
        }
        return found
    }

    /** The pointer to what [ref] refers to; its `#` keeps what is appended apart from the path of a URI. */
    private fun place(ref: String): String = if ('#' in ref) ref else "$ref#"

    private fun enqueue(
        baseline: String,
        current: String,
        direction: Direction,
    ) {
        val refs = Refs(baseline, current, direction)
        if (queued.add(refs)) queue.addLast(refs)
    }

    private data class Refs(
        val baseline: String,
        val current: String,
        val direction: Direction,
    )

    /** One place in the documents; [open] holds the references expanded on the way to it from one side only. */
    private inner class Comparison(
        private val direction: Direction,
        private val pointer: String,
        private val depth: Int = 0,
        private val open: Set<String> = emptySet(),
    ) {
        fun compare(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (++comparisons > MAX_COMPARISONS) {
                fail("they need more than $MAX_COMPARISONS schema comparisons")
            }
            if (depth > MAX_DEPTH) fail("a schema is nested more than $MAX_DEPTH levels deep at $pointer")
            val oldRef = old.ref
            val newRef = new.ref
            val oldExternal = isExternal(oldRef, before)
            val newExternal = isExternal(newRef, after)
            when {
                oldExternal || newExternal -> {
                    // The same URI can name a schema in only one of the documents.
                    if (oldExternal && newExternal && oldRef == newRef) {
                        markUnfollowed()
                        nullability(old, new)
                        keywords(old, new)
                    } else {
                        changedReference()
                    }
                }

                oldRef != null && newRef != null -> {
                    enqueue(oldRef, newRef, direction)
                    nullability(old, new)
                    keywords(old, new)
                }

                oldRef != null -> {
                    oneSided(oldRef, before, old, new) { expanded -> compare(expanded, new) }
                }

                newRef != null -> {
                    oneSided(newRef, after, new, old) { expanded -> compare(old, expanded) }
                }

                else -> {
                    nullability(old, new)
                    keywords(old, new)
                }
            }
        }

        private fun isExternal(
            ref: String?,
            resolver: RefResolver,
        ): Boolean = ref != null && !resolver.isLocal(ref)

        private fun changedReference() = breaking(pointer, "the reference changed and cannot be classified")

        /** Only one side refers to another schema, so its target takes the reference's place. */
        private fun oneSided(
            ref: String,
            resolver: RefResolver,
            referring: SchemaShape,
            inline: SchemaShape,
            next: Comparison.(SchemaShape) -> Unit,
        ) {
            // With nothing left on the other side, a recursive target would be expanded for ever.
            if (inline == SchemaShape.ANY && ref in open) return
            var shape = referring
            val followed = HashSet<String>()
            while (true) {
                val link = shape.ref?.takeIf(resolver::isLocal) ?: break
                if (!followed.add(link)) resolver.fail(link, "leads back to itself")
                shape = shape.over(resolver.resolve(link))
            }
            // While the inline side still says something it bounds the expansion itself, and every level counts.
            val expanded = if (inline == SchemaShape.ANY) open + ref else open
            Comparison(direction, pointer, depth + 1, expanded).next(shape)
        }

        private fun nullability(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (old.nullable == new.nullable || !old.restrictsNull || !new.restrictsNull) return
            if (new.nullable) {
                widening(pointer, "null is now allowed")
            } else {
                narrowing(pointer, "null is no longer allowed")
            }
        }

        private fun keywords(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (old.never || new.never) {
                if (!new.never) widening(pointer, "values are now allowed")
                if (!old.never) narrowing(pointer, "no value is allowed any more")
                return
            }
            // A union on one side only leaves nothing to match the other side's keywords with.
            if ((old.oneOf == null) != (new.oneOf == null) || (old.anyOf == null) != (new.anyOf == null)) {
                breaking(pointer, "'oneOf' or 'anyOf' changed and cannot be classified")
                return
            }
            types(old.types, new.types)
            format(old.format, new.format)
            values(old.values, new.values)
            bound(old.lower, new.lower, 1, "lower bound")
            bound(old.upper, new.upper, -1, "upper bound")
            counts(old, new)
            properties(old, new)
            child(old.items, new.items, "items")
            child(old.additionalProperties, new.additionalProperties, "additionalProperties")
            branches(old.oneOf.orEmpty(), new.oneOf.orEmpty(), "oneOf", ::narrowing, ::widening)
            branches(old.anyOf.orEmpty(), new.anyOf.orEmpty(), "anyOf", ::narrowing, ::widening)
            branches(old.allOf, new.allOf, "allOf", ::widening, ::narrowing)
            discriminator(old.discriminator, new.discriminator)
            // Without a union the subtypes are only named by the mapping, or are the schemas that refer to this one.
            if (old.discriminator != null && old.oneOf == null && old.anyOf == null) markUnfollowed()
            other(old.other, new.other)
        }

        private fun types(
            old: Set<String>?,
            new: Set<String>?,
        ) {
            val narrowed = new != null && (old == null || !old.all { accepts(new, it) })
            val widened = old != null && (new == null || !new.all { accepts(old, it) })
            val at = "$pointer/type"
            when {
                narrowed && widened -> breaking(at, "the type changed from $old to $new")
                narrowed -> narrowing(at, "the type was narrowed to $new")
                widened -> widening(at, "the type was widened from $old")
            }
        }

        private fun accepts(
            types: Set<String>,
            type: String,
        ): Boolean = type in types || (type == "integer" && "number" in types)

        private fun format(
            old: String?,
            new: String?,
        ) {
            if (old == new) return
            val at = "$pointer/format"
            when {
                old == null -> narrowing(at, "the format '$new' was added")
                new == null -> widening(at, "the format '$old' was removed")
                WIDER_FORMAT[old] == new -> widening(at, "the format '$old' became '$new'")
                WIDER_FORMAT[new] == old -> narrowing(at, "the format '$old' became '$new'")
                else -> breaking(at, "the format '$old' became '$new' and cannot be classified")
            }
        }

        private fun values(
            old: Set<String>?,
            new: Set<String>?,
        ) {
            val at = "$pointer/enum"
            when {
                old == null && new == null -> {
                    return
                }

                old == null -> {
                    narrowing(at, "the value is now restricted to an enum")
                }

                new == null -> {
                    widening(at, "the enum restriction was removed")
                }

                else -> {
                    for (value in old) if (value !in new) breaking(at, "the enum value $value was removed")
                    for (value in new) if (value !in old) widening(at, "the enum value $value was added")
                }
            }
        }

        private fun bound(
            old: SchemaShape.Bound?,
            new: SchemaShape.Bound?,
            tighter: Int,
            name: String,
        ) {
            if (old == new) return
            val order = tightness(old, new, tighter)
            if (order > 0) {
                narrowing(pointer, "the $name was tightened")
            } else if (order < 0) {
                widening(pointer, "the $name was loosened")
            }
        }

        /** Positive when [new] accepts less than [old], negative when it accepts more. */
        private fun tightness(
            old: SchemaShape.Bound?,
            new: SchemaShape.Bound?,
            tighter: Int,
        ): Int {
            if (old == null) return 1
            if (new == null) return -1
            val byValue = new.value.compareTo(old.value) * tighter
            return if (byValue != 0) byValue else new.exclusive.compareTo(old.exclusive)
        }

        private fun counts(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            for (keyword in old.counts.keys + new.counts.keys) {
                val tighter = if (keyword.startsWith("min")) 1 else -1
                bound(
                    old.counts[keyword]?.let { SchemaShape.Bound(it, false) },
                    new.counts[keyword]?.let { SchemaShape.Bound(it, false) },
                    tighter,
                    "'$keyword' limit",
                )
            }
        }

        private fun properties(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            val names = LinkedHashSet<String>(old.properties.keys)
            names.addAll(new.properties.keys)
            names.addAll(old.required)
            names.addAll(new.required)
            for (name in names) {
                val at = "$pointer/properties/${escaped(name)}"
                val was = old.properties[name]
                val now = new.properties[name]
                val wasRequired = name in old.required
                val isRequired = name in new.required
                when {
                    was != null && now == null -> {
                        breaking(at, "the property was removed")
                    }

                    was == null && now != null -> {
                        added(at, isRequired)
                    }

                    else -> {
                        if (!wasRequired && isRequired) narrowing(at, "the property became required")
                        if (wasRequired && !isRequired) widening(at, "the property became optional")
                        if (was != null && now != null) descend(at).compare(was, now)
                    }
                }
            }
        }

        private fun added(
            at: String,
            required: Boolean,
        ) {
            if (required && direction == Direction.REQUEST) {
                breaking(at, "a required property was added")
            } else {
                compatible(at, "the property was added")
            }
        }

        private fun child(
            old: SchemaShape?,
            new: SchemaShape?,
            keyword: String,
        ) {
            if (old == null && new == null) return
            descend("$pointer/$keyword").compare(old ?: SchemaShape.ANY, new ?: SchemaShape.ANY)
        }

        /** Branches are matched by their `$ref`, the others by equality. */
        private fun branches(
            old: List<SchemaShape>,
            new: List<SchemaShape>,
            keyword: String,
            removed: (String, String) -> Unit,
            added: (String, String) -> Unit,
        ) {
            val unmatched = LinkedHashMap<Any, ArrayDeque<Int>>()
            old.forEachIndexed { index, branch -> unmatched.getOrPut(branch.ref ?: branch) { ArrayDeque() }.add(index) }
            new.forEachIndexed { index, branch ->
                val match = unmatched[branch.ref ?: branch]?.removeFirstOrNull()
                if (match == null) {
                    added("$pointer/$keyword/$index", "a '$keyword' branch was added")
                } else {
                    descend("$pointer/$keyword/$index").compare(old[match], branch)
                }
            }
            for (index in unmatched.values.flatten()) {
                removed("$pointer/$keyword/$index", "a '$keyword' branch was removed")
            }
        }

        /** The mapping follows the branches: a value the client may send or receive appears or disappears with it. */
        private fun discriminator(
            old: JsonObject?,
            new: JsonObject?,
        ) {
            if (old == new) return
            val at = "$pointer/discriminator"
            val oldMapping = old?.get("mapping") as? JsonObject
            val newMapping = new?.get("mapping") as? JsonObject
            if (oldMapping == null || newMapping == null || old["propertyName"] != new["propertyName"]) {
                breaking(at, "the discriminator changed and cannot be classified")
                return
            }
            for ((name, target) in oldMapping) {
                val mapped = "$at/mapping/${escaped(name)}"
                val now = newMapping[name]
                if (now == null) {
                    narrowing(mapped, "the discriminator value was removed")
                } else if (now != target) {
                    breaking(mapped, "the discriminator value refers to another schema")
                }
            }
            for (name in newMapping.keys) {
                if (name !in oldMapping) widening("$at/mapping/${escaped(name)}", "a discriminator value was added")
            }
        }

        private fun other(
            old: Map<String, JsonElement>,
            new: Map<String, JsonElement>,
        ) {
            for (keyword in old.keys + new.keys) {
                val value = old[keyword]
                if (value != new[keyword]) {
                    breaking("$pointer/${escaped(keyword)}", "'$keyword' changed and cannot be classified")
                } else if (value != null) {
                    if (keyword in DYNAMIC_REFERENCES) markUnfollowed()
                    referenced(value)
                }
            }
        }

        /** How a schema under an unknown keyword is used is unknown, so a change of it in either direction counts. */
        private fun referenced(value: JsonElement) {
            if (value is JsonArray) value.forEach(::referenced)
            if (value !is JsonObject) return
            for ((name, child) in value) {
                if (name in DYNAMIC_REFERENCES && child is JsonPrimitive) markUnfollowed()
                val ref = (child as? JsonPrimitive)?.takeIf { name == "\$ref" && it.isString }?.content
                if (ref == null) {
                    referenced(child)
                } else if (before.isLocal(ref) != after.isLocal(ref)) {
                    changedReference()
                } else if (before.isLocal(ref)) {
                    Direction.entries.forEach { enqueue(ref, ref, it) }
                } else {
                    markUnfollowed()
                }
            }
        }

        private fun descend(at: String): Comparison = Comparison(direction, at, depth + 1, open)

        /** Fewer values are accepted than before: a client may now send one that is rejected. */
        private fun narrowing(
            at: String,
            message: String,
        ) = if (direction == Direction.REQUEST) breaking(at, message) else compatible(at, message)

        /** More values are accepted than before: a client may now receive one it does not know. */
        private fun widening(
            at: String,
            message: String,
        ) = if (direction == Direction.RESPONSE) breaking(at, message) else compatible(at, message)

        private fun breaking(
            at: String,
            message: String,
        ) {
            changes.add(Change(ChangeSeverity.BREAKING, at, message))
        }

        private fun compatible(
            at: String,
            message: String,
        ) {
            changes.add(Change(ChangeSeverity.COMPATIBLE, at, message))
        }

        private fun fail(reason: String): Nothing = throw DocumentException("Cannot compare the OpenAPI documents: $reason")
    }

    internal companion object {
        /** What is wrong with a removed component while some reference was not followed. */
        const val COMPONENT_REMOVED: String = "removed, and a reference that is not followed may lead to it"

        private const val MAX_DEPTH = 200
        private const val MAX_COMPARISONS = 100_000
        private val WIDER_FORMAT = mapOf("int32" to "int64", "float" to "double")

        /** Which schema these mean depends on the way that led to them. */
        private val DYNAMIC_REFERENCES = setOf("\$dynamicRef", "\$recursiveRef")

        private fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")
    }
}
