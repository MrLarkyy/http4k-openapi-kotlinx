package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException

/** Tells whether the schemas of one document accept null, with everything that they refer to. */
internal class NullAcceptance(
    private val resolver: RefResolver,
) {
    /** The higher the [level], the more is accepted. */
    enum class Rule(
        val level: Int,
    ) {
        /** Accepted only because nothing restricts it, as any other value is. */
        UNRESTRICTED(2),

        /** Accepted by every keyword that restricts it. */
        GRANTED(2),

        /** Left to a reference that is not followed or a keyword that is not understood. */
        UNREAD(1),

        /** Not accepted. */
        DENIED(0),

        /** Not accepted, because more than one branch of a `oneOf` accepts it. */
        REPEATED(0),

        /** Said by a schema that is still being looked at, so it adds nothing. Never the result for a whole schema. */
        CIRCULAR(0),
        ;

        val accepts: Boolean get() = level == GRANTED.level
    }

    private val known = HashMap<String, Rule>()

    /** The references on the way to the schema that is looked at, with how many are around each. */
    private val open = HashMap<String, Int>()

    /** The outermost of the [open] references that the schema looked at leads back to. */
    private var outermost = Int.MAX_VALUE
    private var steps = 0

    fun of(shape: SchemaShape): Rule = whole(of(shape, 0))

    /** A schema that says of null only what it says itself does not restrict it. */
    private fun whole(rule: Rule): Rule = if (rule == Rule.CIRCULAR) Rule.UNRESTRICTED else rule

    private fun of(
        shape: SchemaShape,
        depth: Int,
    ): Rule {
        if (++steps > MAX_STEPS) {
            throw DocumentException(
                "Cannot compare the OpenAPI documents: whether their schemas accept null needs more than $MAX_STEPS steps",
            )
        }
        if (depth > MAX_DEPTH) {
            throw DocumentException(
                "Cannot compare the OpenAPI documents: whether a schema accepts null is more than $MAX_DEPTH references away",
            )
        }
        if (shape.never) return Rule.DENIED
        val written = shape.written
        written.joinedNull?.let { return it }

        val rules = shape.allOf.mapTo(ArrayList()) { of(it, depth + 1) }
        written.valueNull?.let { rules.add(rule(it)) }
        shape.oneOf?.let { branches ->
            val said = branches.map { of(it, depth + 1) }
            val accepting = said.count { it.accepts } + written.oneOfNulls
            rules.add(
                when {
                    accepting > 1 -> Rule.REPEATED
                    Rule.UNREAD in said -> Rule.UNREAD
                    else -> rule(accepting == 1)
                },
            )
        }
        shape.anyOf?.let { branches ->
            val said = branches.map { of(it, depth + 1) }
            rules.add(
                when {
                    written.anyOfNull || said.any { it.accepts } -> Rule.GRANTED
                    Rule.UNREAD in said -> Rule.UNREAD
                    else -> Rule.DENIED
                },
            )
        }
        val ref = shape.ref
        if (ref != null) rules.add(if (resolver.isLocal(ref)) target(ref, depth) else Rule.UNREAD)
        if (!shape.isModelled) rules.add(Rule.UNREAD)
        val rest = STRONGEST_FIRST.firstOrNull { it in rules } ?: Rule.UNRESTRICTED
        val own = if (written.orNull && !rest.accepts) Rule.GRANTED else rest
        return when {
            !written.eitherNull || own == Rule.UNREAD -> own
            own.accepts -> Rule.REPEATED
            else -> Rule.GRANTED
        }
    }

    private fun rule(accepts: Boolean): Rule = if (accepts) Rule.GRANTED else Rule.DENIED

    private fun target(
        ref: String,
        depth: Int,
    ): Rule {
        known[ref]?.let { return it }
        open[ref]?.let { place ->
            outermost = minOf(outermost, place)
            return Rule.CIRCULAR
        }
        val besides = outermost
        val place = open.size
        outermost = Int.MAX_VALUE
        open[ref] = place
        val rule = of(resolver.resolve(ref), depth + 1)
        open.remove(ref)
        if (outermost < place) {
            // It leaves out a schema further out, so from another start it can say something else.
            outermost = minOf(outermost, besides)
            return rule
        }
        outermost = besides
        return whole(rule).also { known[ref] = it }
    }

    private companion object {
        private const val MAX_STEPS = 10_000_000
        private const val MAX_DEPTH = 1000

        /** All keywords of a schema apply, so the first of these that one of them says is what the schema says. */
        private val STRONGEST_FIRST = listOf(Rule.DENIED, Rule.REPEATED, Rule.UNREAD, Rule.GRANTED, Rule.CIRCULAR)
    }
}
