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
    private val harmless = HashSet<Target>()
    private val harmful = HashSet<Target>()
    private var comparisons = 0

    /**
     * The changes between two schemas and everything they refer to. The current one is at [pointer], the other one at
     * [baselinePointer].
     */
    fun compare(
        baseline: JsonElement?,
        current: JsonElement?,
        direction: Direction,
        pointer: String,
        baselinePointer: String = pointer,
    ): SchemaChanges {
        changes.clear()
        val verdict = Verdict()
        Comparison(verdict, direction, baselinePointer, pointer)
            .compare(SchemaShape.of(baseline, before.dialect), SchemaShape.of(current, after.dialect))
        while (queue.isNotEmpty()) {
            val (refs, own) = queue.removeFirst()
            Comparison(own, refs.direction, SchemaPlace.of(refs.baseline), SchemaPlace.of(refs.current), strict = refs.strict)
                .compare(before.resolve(refs.baseline), after.resolve(refs.current))
        }
        return SchemaChanges(changes.toList(), verdict.breaks)
    }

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
            joined = joined.over(resolver.resolve(link), link)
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
     * What a member of an `allOf` that only one side has refers to by [ref], and what decides whether leaving it out or
     * adding it breaks a client: what the reference says of [null][NullAcceptance], the [direction], which is that of the
     * requests when it was removed and that of the responses when it was added, and whether the place is [strict].
     */
    private data class Target(
        val ref: String,
        val rule: NullAcceptance.Rule,
        val direction: Direction,
        val strict: Boolean,
    )

    /** Tells only whether a member of an `allOf` breaks a client. It looks at each target once, in the order of [seen]. */
    private class Judgement {
        val seen = LinkedHashSet<Target>()
    }

    /**
     * One place in the documents, [was] in the baseline and [now] in the current one; [open] holds the references expanded
     * on the way to it from one side only. [strict] marks a place in or below a schema that the comparison does not model,
     * where no change is known to be harmless. The changes that are found for a [judgement] are not reported.
     */
    private inner class Comparison(
        private val verdict: Verdict,
        private val direction: Direction,
        private val was: String,
        private val now: String,
        private val depth: Int = 0,
        private val open: Set<String> = emptySet(),
        private val strict: Boolean = false,
        private val judgement: Judgement? = null,
    ) {
        fun compare(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (judgement != null && verdict.breaks) return
            aligned(old.alongside(new), new.alongside(old))
        }

        private fun aligned(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (!strict && isEntangled(old, new)) {
                Comparison(verdict, direction, was, now, depth, open, strict = true, judgement).compare(old, new)
                return
            }
            if (++comparisons > MAX_COMPARISONS) {
                fail("they need more than $MAX_COMPARISONS schema comparisons")
            }
            if (depth > MAX_DEPTH) fail("a schema is nested more than $MAX_DEPTH levels deep at $now")
            val at = SchemaPlaces(SchemaPlace(was, old), SchemaPlace(now, new))
            val oldRef = old.ref
            val newRef = new.ref
            val oldExternal = isExternal(oldRef, before)
            val newExternal = isExternal(newRef, after)
            when {
                oldExternal || newExternal -> {
                    // The same URI can name a schema in only one of the documents.
                    if (oldExternal && newExternal && oldRef == newRef) {
                        nullability(old, new)
                        keywords(old, new, at)
                    } else {
                        changedReference(if (newRef != null) at.now.inner else at.was.inner)
                    }
                }

                oldRef != null && newRef != null -> {
                    enqueue(Refs(oldRef, newRef, direction, strict), verdict)
                    nullability(old, new)
                    keywords(old, new, at)
                }

                (oldRef != null && isJudged(oldRef, old, new, nullBefore)) ||
                    (newRef != null && isJudged(newRef, new, old, nullAfter)) -> {
                    return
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
                    keywords(old, new, at)
                }
            }
        }

        /**
         * Whether an `allOf` member that only [old] or only [new] is, the other one accepting everything, does more than
         * restrict values, so that the change breaks a client although it accepts more in a request or less in a
         * response. It is compared as what stands in its place is, so it counts like its keywords would beside the `allOf`.
         */
        private fun isHarmful(
            old: SchemaShape,
            new: SchemaShape,
        ): Boolean {
            // Any change is breaking there, so nothing depends on this one.
            if (strict) return false
            if (judgement != null) {
                Comparison(verdict, direction, was, now, depth + 1, open, judgement = judgement).compare(old, new)
                return verdict.breaks
            }
            val own = Verdict()
            val looking = Judgement()
            val reported = changes.size
            Comparison(own, direction, was, now, depth + 1, judgement = looking).compare(old, new)
            changes.subList(reported, changes.size).clear()
            if (!own.breaks) {
                harmless.addAll(looking.seen)
            } else if (old.isBareReference || new.isBareReference) {
                looking.seen.firstOrNull()?.let(harmful::add)
            }
            return own.breaks
        }

        /** Whether the target of [ref], which [shape] is and the [inline] other side lacks, needs no other look. */
        private fun isJudged(
            ref: String,
            shape: SchemaShape,
            inline: SchemaShape,
            nulls: NullAcceptance,
        ): Boolean {
            if (judgement == null || inline != SchemaShape.ANY || !shape.isBareReference) return false
            val target = Target(ref, nulls.of(shape), direction, strict)
            if (target in harmful) verdict.broken()
            return target in harmful || target in harmless || !judgement.seen.add(target)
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

        private fun changedReference(at: String) = breaking(at, "the reference changed and cannot be classified")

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
            return Comparison(verdict, direction, was, now, depth + 1, expanded, strict, judgement)
        }

        private fun nullability(
            old: SchemaShape,
            new: SchemaShape,
        ) {
            if (old.never || new.never) return
            val before = nullBefore.of(old)
            val after = nullAfter.of(new)
            if (before == after && before == NullAcceptance.Rule.UNREAD) {
                if (!saysSameOfNull(old, new)) breaking(now, "what is said of null changed and cannot be classified")
            } else if (before.level == after.level) {
                if (old.values != null && !old.written.unlistedNull && new.written.unlistedNull) {
                    narrowing(now, "null is no longer listed in the enum")
                }
            } else if (isRepeated(before, after) || !(isUnrestricted(before, after) || saysSameOfNull(old, new))) {
                if (after.level > before.level) {
                    widening(now, "null is now allowed")
                } else {
                    narrowing(now, "null is no longer allowed")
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
            at: SchemaPlaces,
        ) {
            if (old.never || new.never) {
                if (!new.never) widening(at.now.inner, "values are now allowed")
                if (!old.never) narrowing(at.now.inner, "no value is allowed any more")
                return
            }
            // A union on one side only leaves nothing to match the other side's keywords with.
            if ((old.oneOf == null) != (new.oneOf == null) || (old.anyOf == null) != (new.anyOf == null)) {
                breaking(at.now.inner, "'oneOf' or 'anyOf' changed and cannot be classified")
                return
            }
            types(old.types, new.types, at.keyword("type"))
            format(old.format, new.format, at.keyword("format"))
            values(old.values, new.values, new.types?.isEmpty() == true, at)
            bound(old.lower, new.lower, 1, "lower bound", at)
            bound(old.upper, new.upper, -1, "upper bound", at)
            counts(old, new, at)
            properties(old, new, at)
            child(old.items, new.items, "items", old.written.anyItems == new.written.anyItems, at)
            child(
                old.additionalProperties,
                new.additionalProperties,
                "additionalProperties",
                old.written.anyProperties == new.written.anyProperties,
                at,
            )
            oneOf(old, new, at)
            branches(old.anyOf.orEmpty(), new.anyOf.orEmpty(), "anyOf", at, ::narrowing, ::widening)
            branches(
                old.allOf,
                new.allOf,
                "allOf",
                at,
                ::widening,
                ::narrowing,
                // Fewer or more rules, unless the member does something else than to restrict values.
                removedBreaks = { direction == Direction.REQUEST && isHarmful(old.allOf[it], SchemaShape.ANY) },
                addedBreaks = { direction == Direction.RESPONSE && isHarmful(SchemaShape.ANY, new.allOf[it]) },
                pairsInline = true,
            )
            discriminator(old.discriminator, new.discriminator, at)
            other(old.other, new.other, at)
            conflicts(old.conflicts, new.conflicts, at)
        }

        private fun conflicts(
            old: Map<String, List<Any?>>,
            new: Map<String, List<Any?>>,
            at: SchemaPlaces,
        ) {
            for (keyword in old.keys + new.keys) {
                if (old[keyword] != new[keyword]) {
                    breaking(
                        at.keyword(keyword),
                        "'$keyword' next to a reference conflicts with its target and cannot be classified",
                    )
                }
            }
        }

        private fun types(
            old: Set<String>?,
            new: Set<String>?,
            at: String,
        ) {
            val narrowed = new != null && (old == null || !old.all { accepts(new, it) })
            val widened = old != null && (new == null || !new.all { accepts(old, it) })
            when {
                narrowed && widened -> breaking(at, "the type changed from ${named(old)} to ${named(new)}")
                narrowed -> narrowing(at, "the type was narrowed to ${named(new)}")
                widened -> widening(at, "the type was widened from ${named(old)}")
            }
        }

        /** The [types] as a message names them; null is not among them, so without any other it is the only one. */
        private fun named(types: Set<String>?): String = types.orEmpty().ifEmpty { setOf("null") }.toString()

        private fun accepts(
            types: Set<String>,
            type: String,
        ): Boolean = type in types || (type == "integer" && "number" in types)

        private fun format(
            old: String?,
            new: String?,
            at: String,
        ) {
            if (old == new) return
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
            isNowNull: Boolean,
            at: SchemaPlaces,
        ) {
            when {
                old == null && new == null -> {
                    return
                }

                old == null -> {
                    narrowing(at.keyword("enum"), "the value is now restricted to an enum")
                }

                new == null -> {
                    // A schema for null alone is known by its type, also when it is written as an enum.
                    widening(at.keyword("enum"), if (isNowNull) "the enum values gave way to null" else "the enum restriction was removed")
                }

                else -> {
                    val removed = at.before("enum")
                    val added = at.keyword("enum")
                    for (value in old) if (value !in new) breaking(removed, "the enum value $value was removed")
                    for (value in new) if (value !in old) widening(added, "the enum value $value was added")
                }
            }
        }

        private fun bound(
            old: SchemaShape.Bound?,
            new: SchemaShape.Bound?,
            tighter: Int,
            name: String,
            at: SchemaPlaces,
        ) {
            if (old == new) return
            val holder = if (new == null) at.was.inner else at.now.inner
            val order = tightness(old, new, tighter)
            if (order > 0) {
                narrowing(holder, "the $name was tightened")
            } else if (order < 0) {
                widening(holder, "the $name was loosened")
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
            at: SchemaPlaces,
        ) {
            for (keyword in old.counts.keys + new.counts.keys) {
                val tighter = if (keyword.startsWith("min")) 1 else -1
                bound(
                    old.counts[keyword]?.let { SchemaShape.Bound(it, false) },
                    new.counts[keyword]?.let { SchemaShape.Bound(it, false) },
                    tighter,
                    "'$keyword' limit",
                    at,
                )
            }
        }

        private fun properties(
            old: SchemaShape,
            new: SchemaShape,
            at: SchemaPlaces,
        ) {
            val names = LinkedHashSet<String>(old.properties.keys)
            names.addAll(new.properties.keys)
            names.addAll(old.required)
            names.addAll(new.required)
            for (name in names) {
                val before = old.properties[name]
                val after = new.properties[name]
                val oldPlace = at.was.property(name)
                val newPlace = at.now.property(name)
                val wasRequired = name in old.required
                val isRequired = name in new.required
                when {
                    before != null && oldPlace != null && after != null && newPlace != null -> {
                        required(newPlace, "the property", wasRequired, isRequired)
                        descend(oldPlace, newPlace).compare(before, after)
                    }

                    oldPlace != null -> {
                        breaking(oldPlace, "the property was removed")
                    }

                    after != null && newPlace != null -> {
                        val others = old.additionalProperties ?: SchemaShape.ANY.takeIf { old.written.anyProperties }
                        declared(at.was.keyword("additionalProperties") ?: newPlace, newPlace, others, after, wasRequired, isRequired)
                    }

                    // Only the list of required ones names it.
                    else -> {
                        val list = if (isRequired) at.keyword("required") else at.before("required")
                        required(list, "the property '$name'", wasRequired, isRequired)
                    }
                }
            }
        }

        private fun required(
            at: String,
            subject: String,
            wasRequired: Boolean,
            isRequired: Boolean,
        ) {
            if (!wasRequired && isRequired) narrowing(at, "$subject became required")
            if (wasRequired && !isRequired) widening(at, "$subject became optional")
        }

        /**
         * A property without a schema of its own had the one of `additionalProperties`, given here as [others], which was
         * at [othersAt]. Without that a client only knows of the property when it was required, and could then send or
         * receive any value.
         */
        private fun declared(
            othersAt: String,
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
            descend(othersAt, at).compare(was, now)
        }

        private fun added(
            at: String,
            message: String,
            breaks: Boolean,
        ) = if (breaks) breaking(at, message) else compatible(at, message)

        private fun oneOf(
            old: SchemaShape,
            new: SchemaShape,
            at: SchemaPlaces,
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
                at,
                removed = ::narrowing,
                added = ::widening,
                removedBreaks = { !removable.isApart(it) },
                addedBreaks = { !addable.isApart(it) },
            )
        }

        private fun child(
            old: SchemaShape?,
            new: SchemaShape?,
            keyword: String,
            sameWhenAbsent: Boolean,
            at: SchemaPlaces,
        ) {
            if (old == null && new == null) {
                // To `unevaluatedProperties` and the like it is not the same whether nothing or `true` stands here.
                if (strict && !sameWhenAbsent) breaking(at.keyword(keyword), "'$keyword' changed and cannot be classified")
                return
            }
            descend(at.before(keyword), at.keyword(keyword)).compare(old ?: SchemaShape.ANY, new ?: SchemaShape.ANY)
        }

        /** [removedBreaks] and [addedBreaks] tell of a branch whether [removed] and [added] are too lenient for it. */
        private fun branches(
            old: List<SchemaShape>,
            new: List<SchemaShape>,
            keyword: String,
            at: SchemaPlaces,
            removed: (String, String) -> Unit,
            added: (String, String) -> Unit,
            removedBreaks: (Int) -> Boolean = { false },
            addedBreaks: (Int) -> Boolean = { false },
            pairsInline: Boolean = false,
        ) {
            val matches = BranchMatches(old, new, pairsInline)
            matches.origins.forEachIndexed { index, origin ->
                val place = at.now.branch(keyword, index)
                if (origin != null) {
                    descend(at.was.branch(keyword, origin), place).compare(old[origin], new[index])
                } else {
                    val report: (String, String) -> Unit = if (addedBreaks(index)) ::breaking else added
                    report(place, "a '$keyword' branch was added")
                }
            }
            for (index in matches.removed) {
                val report: (String, String) -> Unit = if (removedBreaks(index)) ::breaking else removed
                report(at.was.branch(keyword, index), "a '$keyword' branch was removed")
            }
        }

        /** The mapping follows the branches: a value the client may send or receive appears or disappears with it. */
        private fun discriminator(
            old: JsonObject?,
            new: JsonObject?,
            at: SchemaPlaces,
        ) {
            if (old == new) return
            val oldMapping = old?.get("mapping") as? JsonObject
            val newMapping = new?.get("mapping") as? JsonObject
            val others = (old.orEmpty().keys + new.orEmpty().keys).filterNot { it == "mapping" || it.startsWith("x-") }
            if (oldMapping == null || newMapping == null || others.any { old[it] != new[it] }) {
                breaking(at.keyword("discriminator"), "the discriminator changed and cannot be classified")
                return
            }
            val oldPlace = "${at.before("discriminator")}/mapping"
            val newPlace = "${at.keyword("discriminator")}/mapping"
            for ((name, target) in oldMapping) {
                val mapped = newMapping[name]
                if (mapped == null) {
                    narrowing("$oldPlace/${SchemaPlace.escaped(name)}", "the discriminator value was removed")
                } else if (mapped != target) {
                    breaking("$newPlace/${SchemaPlace.escaped(name)}", "the discriminator value refers to another schema")
                }
            }
            for (name in newMapping.keys) {
                if (name !in oldMapping) widening("$newPlace/${SchemaPlace.escaped(name)}", "a discriminator value was added")
            }
        }

        private fun other(
            old: Map<String, JsonElement>,
            new: Map<String, JsonElement>,
            at: SchemaPlaces,
        ) {
            for (keyword in old.keys + new.keys) {
                val value = old[keyword]
                if (value != new[keyword]) {
                    breaking(at.keyword(keyword), "'$keyword' changed and cannot be classified")
                } else if (value != null && DocumentMember.OBJECT.holds(keyword)) {
                    referenced(value, DocumentMember.OBJECT.member(keyword), at)
                }
            }
        }

        /** How a schema under an unknown keyword is used is unknown, so any change of it counts. */
        private fun referenced(
            value: JsonElement,
            holder: DocumentMember,
            at: SchemaPlaces,
        ) {
            if (value is JsonArray) value.forEach { referenced(it, holder.element(), at) }
            if (value !is JsonObject) return
            for ((name, child) in value) {
                if (!holder.holds(name)) continue
                val ref = (child as? JsonPrimitive)?.takeIf { name == "\$ref" && it.isString }?.content
                if (ref == null) {
                    referenced(child, holder.member(name), at)
                } else if (before.isLocal(ref) != after.isLocal(ref)) {
                    changedReference(at.now.inner)
                } else if (before.isLocal(ref)) {
                    enqueue(Refs(ref, ref, direction, strict = true), verdict)
                }
            }
        }

        private fun descend(
            was: String,
            now: String,
        ): Comparison = Comparison(verdict, direction, was, now, depth + 1, open, strict, judgement)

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
    }
}
