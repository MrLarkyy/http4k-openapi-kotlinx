package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
    private val nullBefore = NullAcceptance(before)
    private val nullAfter = NullAcceptance(after)
    private val partsBefore = SchemaParts(before)
    private val partsAfter = SchemaParts(after)
    private val queue = ArrayDeque<Pair<Refs, Verdict>>()
    private val verdicts = HashMap<Refs, Verdict>()
    private val changes = ArrayList<Change>()
    private var comparisons = 0

    /** The changes between two schemas and everything they refer to. */
    fun compare(
        baseline: JsonElement?,
        current: JsonElement?,
        direction: Direction,
        pointer: String,
    ): SchemaChanges {
        changes.clear()
        val verdict = Verdict()
        Comparison(verdict, direction, pointer)
            .compare(SchemaShape.of(baseline, before.dialect), SchemaShape.of(current, after.dialect))
        while (queue.isNotEmpty()) {
            val (refs, own) = queue.removeFirst()
            Comparison(own, refs.direction, place(refs.current), strict = refs.strict)
                .compare(before.resolve(refs.baseline), after.resolve(refs.current))
        }
        return SchemaChanges(changes.toList(), verdict.breaks)
    }

    /** The pointer to what [ref] refers to; its `#` keeps what is appended apart from the path of a URI. */
    private fun place(ref: String): String = if ('#' in ref) ref else "$ref#"

    /** Has the schemas at [refs] compared, unless they were before, and makes their verdict count for the [referrer]. */
    private fun enqueue(
        refs: Refs,
        referrer: Verdict,
    ) {
        val verdict = verdicts.getOrPut(refs) { Verdict().also { queue.addLast(refs to it) } }
        if (verdict.breaks) referrer.broken() else verdict.referrers.add(referrer)
    }

    /**
     * Whether two schemas, with all that they refer to, have a breaking change. It is remembered, because their changes
     * are only listed for the first place that uses them.
     */
    private class Verdict {
        val referrers = ArrayList<Verdict>()
        var breaks = false
            private set

        fun broken() {
            val pending = ArrayDeque(listOf(this))
            while (pending.isNotEmpty()) {
                val verdict = pending.removeLast()
                if (verdict.breaks) continue
                verdict.breaks = true
                pending.addAll(verdict.referrers)
                verdict.referrers.clear()
            }
        }
    }

    /** [shape] joined with everything its local references lead to; an external reference stays. */
    private fun followed(
        shape: SchemaShape,
        resolver: RefResolver,
        nulls: NullAcceptance,
    ): SchemaShape {
        if (shape.ref?.takeIf(resolver::isLocal) == null) return shape
        var joined = shape
        val seen = HashSet<String>()
        while (true) {
            val link = joined.ref?.takeIf(resolver::isLocal) ?: break
            if (!seen.add(link)) resolver.fail(link, "leads back to itself")
            joined = joined.over(resolver.resolve(link))
        }
        val rule = nulls.of(shape)
        return joined.copy(
            nullable = rule == NullAcceptance.Rule.GRANTED || rule == NullAcceptance.Rule.UNREAD,
            written = joined.written.copy(joinedNull = rule),
        )
    }

    private data class Refs(
        val baseline: String,
        val current: String,
        val direction: Direction,
        val strict: Boolean,
    )

    /**
     * One place in the documents; [open] holds the references expanded on the way to it from one side only. [strict]
     * marks a place in or below a schema that the comparison does not model, where no change is known to be harmless.
     */
    private inner class Comparison(
        private val verdict: Verdict,
        private val direction: Direction,
        private val pointer: String,
        private val depth: Int = 0,
        private val open: Set<String> = emptySet(),
        private val strict: Boolean = false,
    ) {
        fun compare(
            old: SchemaShape,
            new: SchemaShape,
        ) = aligned(old.alongside(new), new.alongside(old))

        private fun aligned(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (!strict && isEntangled(old, new)) {
                Comparison(verdict, direction, pointer, depth, open, strict = true).compare(old, new)
                return
            }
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
                        nullability(old, new)
                        keywords(old, new)
                    } else {
                        changedReference()
                    }
                }

                oldRef != null && newRef != null -> {
                    enqueue(Refs(oldRef, newRef, direction, strict), verdict)
                    nullability(old, new)
                    keywords(old, new)
                }

                oldRef != null -> {
                    val expanded = if (isUnbounded(oldRef, new)) old.copy(ref = null) else followed(old, before, nullBefore)
                    expanding(oldRef, new).compare(expanded, new)
                }

                newRef != null -> {
                    val expanded = if (isUnbounded(newRef, old)) new.copy(ref = null) else followed(new, after, nullAfter)
                    expanding(newRef, old).compare(old, expanded)
                }

                else -> {
                    nullability(old, new)
                    keywords(old, new)
                }
            }
        }

        /** Whether a change of one keyword can mean something else than it does by itself. */
        private fun isEntangled(
            old: SchemaShape,
            new: SchemaShape,
        ): Boolean =
            !old.isModelled || !new.isModelled || partsBefore.overlap(old) || partsAfter.overlap(new) ||
                partsBefore.moved(old, new, partsAfter)

        private fun isExternal(
            ref: String?,
            resolver: RefResolver,
        ): Boolean = ref != null && !resolver.isLocal(ref)

        private fun changedReference() = breaking(pointer, "the reference changed and cannot be classified")

        /**
         * Whether [ref], which only one side has, would be expanded for ever: the [inline] other side has nothing left to
         * say, and the target was expanded before. Only what stands next to the reference is left to compare then.
         */
        private fun isUnbounded(
            ref: String,
            inline: SchemaShape,
        ): Boolean = inline == SchemaShape.ANY && ref in open

        /** The comparison in which the target of [ref], which only one side has, takes the place of the reference. */
        private fun expanding(
            ref: String,
            inline: SchemaShape,
        ): Comparison {
            // While the inline side still says something it bounds the expansion itself, and every level counts.
            val expanded = if (inline == SchemaShape.ANY) open + ref else open
            return Comparison(verdict, direction, pointer, depth + 1, expanded, strict)
        }

        private fun nullability(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (old.never || new.never) return
            val was = nullBefore.of(old)
            val now = nullAfter.of(new)
            if (was == now && was == NullAcceptance.Rule.UNREAD) {
                if (!saysSameOfNull(old, new)) breaking(pointer, "what is said of null changed and cannot be classified")
            } else if (was.level == now.level) {
                if (old.values != null && !old.written.unlistedNull && new.written.unlistedNull) {
                    narrowing(pointer, "null is no longer listed in the enum")
                }
            } else if (isRepeated(was, now) || !(isUnrestricted(was, now) || saysSameOfNull(old, new))) {
                if (now.level > was.level) {
                    widening(pointer, "null is now allowed")
                } else {
                    narrowing(pointer, "null is no longer allowed")
                }
            }
        }

        /** Whether a `oneOf` rejects null for being accepted twice, so that a branch accepting less makes it accept more. */
        private fun isRepeated(
            was: NullAcceptance.Rule,
            now: NullAcceptance.Rule,
        ): Boolean = was == NullAcceptance.Rule.REPEATED || now == NullAcceptance.Rule.REPEATED

        /** Whether null is accepted or rejected like any other value, which the keyword that restricts it is reported for. */
        private fun isUnrestricted(
            was: NullAcceptance.Rule,
            now: NullAcceptance.Rule,
        ): Boolean = was == NullAcceptance.Rule.UNRESTRICTED || now == NullAcceptance.Rule.UNRESTRICTED

        /** Whether only what the schemas refer to can differ about null, which is compared and reported by itself. */
        private fun saysSameOfNull(
            old: SchemaShape,
            new: SchemaShape,
        ): Boolean {
            val was = old.written
            val now = new.written
            return was.joinedNull == null && now.joinedNull == null &&
                was.orNull == now.orNull && was.eitherNull == now.eitherNull && was.valueNull == now.valueNull &&
                was.oneOfNulls == now.oneOfNulls && was.anyOfNull == now.anyOfNull &&
                old.oneOf == new.oneOf && old.anyOf == new.anyOf && old.allOf == new.allOf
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
            child(old.items, new.items, "items", old.written.anyItems == new.written.anyItems)
            child(
                old.additionalProperties,
                new.additionalProperties,
                "additionalProperties",
                old.written.anyProperties == new.written.anyProperties,
            )
            oneOf(old, new)
            branches(old.anyOf.orEmpty(), new.anyOf.orEmpty(), "anyOf", ::narrowing, ::widening)
            branches(
                old.allOf,
                new.allOf,
                "allOf",
                ::widening,
                ::narrowing,
                // Fewer rules, but a property that the client sends is not known any more.
                removedBreaks = { partsBefore.mayDeclareProperties(old.allOf[it]) },
                pairsInline = true,
            )
            discriminator(old.discriminator, new.discriminator)
            other(old.other, new.other)
            conflicts(old.conflicts, new.conflicts)
        }

        private fun conflicts(
            old: Map<String, List<Any?>>,
            new: Map<String, List<Any?>>,
        ) {
            for (keyword in old.keys + new.keys) {
                if (old[keyword] != new[keyword]) {
                    breaking(
                        "$pointer/${escaped(keyword)}",
                        "'$keyword' next to a reference conflicts with its target and cannot be classified",
                    )
                }
            }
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
                        val others = old.additionalProperties ?: SchemaShape.ANY.takeIf { old.written.anyProperties }
                        declared(at, others, now, wasRequired, isRequired)
                    }

                    else -> {
                        if (!wasRequired && isRequired) narrowing(at, "the property became required")
                        if (wasRequired && !isRequired) widening(at, "the property became optional")
                        if (was != null && now != null) descend(at).compare(was, now)
                    }
                }
            }
        }

        /**
         * A property without a schema of its own had the one of `additionalProperties`, given here as [others]. Without
         * that a client only knows of the property when it was required, and could then send or receive any value.
         */
        private fun declared(
            at: String,
            others: SchemaShape?,
            now: SchemaShape,
            wasRequired: Boolean,
            isRequired: Boolean,
        ) {
            when {
                wasRequired && !isRequired -> {
                    widening(at, "the property became optional")
                }

                isRequired && !wasRequired -> {
                    added(at, "a required property was added", breaks = direction == Direction.REQUEST)
                }

                // Closed to other properties, it accepted no value, which the comparison below reports.
                others?.never != true -> {
                    added(at, "the property was added", breaks = false)
                }
            }
            val was = others ?: SchemaShape.ANY.takeIf { wasRequired } ?: return
            descend(at).compare(was, now)
        }

        private fun added(
            at: String,
            message: String,
            breaks: Boolean,
        ) = if (breaks) breaking(at, message) else compatible(at, message)

        private fun oneOf(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            val was = old.oneOf.orEmpty()
            val now = new.oneOf.orEmpty()
            val removable = DisjointBranches(was, old.discriminator != null) { followed(it, before, nullBefore) }
            val addable = DisjointBranches(now, new.discriminator != null) { followed(it, after, nullAfter) }
            // A value that two branches accept is rejected, so a branch that may overlap another narrows as well.
            branches(
                was,
                now,
                "oneOf",
                removed = { at, message -> narrowing(at, message) },
                added = { at, message -> widening(at, message) },
                removedBreaks = { !removable.isApart(it) },
                addedBreaks = { !addable.isApart(it) },
            )
        }

        private fun child(
            old: SchemaShape?,
            new: SchemaShape?,
            keyword: String,
            sameWhenAbsent: Boolean,
        ) {
            if (old == null && new == null) {
                // To `unevaluatedProperties` and the like it is not the same whether nothing or `true` stands here.
                if (strict && !sameWhenAbsent) breaking("$pointer/$keyword", "'$keyword' changed and cannot be classified")
                return
            }
            descend("$pointer/$keyword").compare(old ?: SchemaShape.ANY, new ?: SchemaShape.ANY)
        }

        /** [removedBreaks] and [addedBreaks] tell of a branch whether [removed] and [added] are too lenient for it. */
        private fun branches(
            old: List<SchemaShape>,
            new: List<SchemaShape>,
            keyword: String,
            removed: (String, String) -> Unit,
            added: (String, String) -> Unit,
            removedBreaks: (Int) -> Boolean = { false },
            addedBreaks: (Int) -> Boolean = { false },
            pairsInline: Boolean = false,
        ) {
            val matches = BranchMatches(old, new, pairsInline)
            matches.origins.forEachIndexed { index, origin ->
                val at = "$pointer/$keyword/$index"
                if (origin != null) {
                    descend(at).compare(old[origin], new[index])
                } else {
                    val report: (String, String) -> Unit = if (addedBreaks(index)) ::breaking else added
                    report(at, "a '$keyword' branch was added")
                }
            }
            for (index in matches.removed) {
                val report: (String, String) -> Unit = if (removedBreaks(index)) ::breaking else removed
                report("$pointer/$keyword/$index", "a '$keyword' branch was removed")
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
            val others = (old.orEmpty().keys + new.orEmpty().keys).filterNot { it == "mapping" || it.startsWith("x-") }
            if (oldMapping == null || newMapping == null || others.any { old[it] != new[it] }) {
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
                } else if (value != null && DocumentMember.OBJECT.holds(keyword)) {
                    referenced(value, DocumentMember.OBJECT.member(keyword))
                }
            }
        }

        /** How a schema under an unknown keyword is used is unknown, so any change of it counts. */
        private fun referenced(
            value: JsonElement,
            holder: DocumentMember,
        ) {
            if (value is JsonArray) value.forEach { referenced(it, holder.element()) }
            if (value !is JsonObject) return
            for ((name, child) in value) {
                if (!holder.holds(name)) continue
                val ref = (child as? JsonPrimitive)?.takeIf { name == "\$ref" && it.isString }?.content
                if (ref == null) {
                    referenced(child, holder.member(name))
                } else if (before.isLocal(ref) != after.isLocal(ref)) {
                    changedReference()
                } else if (before.isLocal(ref)) {
                    enqueue(Refs(ref, ref, direction, strict = true), verdict)
                }
            }
        }

        private fun descend(at: String): Comparison = Comparison(verdict, direction, at, depth + 1, open, strict)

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
            reason: String? = null,
        ) {
            changes.add(Change(ChangeSeverity.BREAKING, at, message, reason))
            verdict.broken()
        }

        /** A change that breaks no client, unless it is in or below a schema that the comparison does not model. */
        private fun compatible(
            at: String,
            message: String,
        ) {
            if (strict) breaking(at, message, ENTANGLED) else changes.add(Change(ChangeSeverity.COMPATIBLE, at, message))
        }

        private fun fail(reason: String): Nothing = throw DocumentException("Cannot compare the OpenAPI documents: $reason")
    }

    private companion object {
        private const val MAX_DEPTH = 200
        private const val MAX_COMPARISONS = 100_000
        private const val ENTANGLED =
            "cannot be classified, as another keyword of a schema around it can apply to the same values"
        private val WIDER_FORMAT = mapOf("int32" to "int64", "float" to "double")

        private fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")
    }
}
