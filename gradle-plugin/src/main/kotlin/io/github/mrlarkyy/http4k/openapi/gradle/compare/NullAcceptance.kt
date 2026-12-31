package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException

/** Tells whether the schemas of one document accept null, with everything that they refer to. */
internal class NullAcceptance(
    private val resolver: RefResolver,
) {
    enum class Rule {
        /** Accepted only because nothing restricts it, as any other value is. */
        UNRESTRICTED,

        /** Accepted by every keyword that restricts it. */
        GRANTED,

        /** Not accepted, or not known to be. */
        DENIED,

        /** Not accepted, because more than one branch of a `oneOf` accepts it. */
        REPEATED,
        ;

        val accepts: Boolean get() = this == UNRESTRICTED || this == GRANTED
    }

    private val known = HashMap<String, Rule>()
    private val open = HashSet<String>()

    fun of(shape: SchemaShape): Rule = of(shape, 0)

    private fun of(
        shape: SchemaShape,
        depth: Int,
    ): Rule {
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
            val accepting = accepting(branches, depth) + if (written.oneOfNull) 1 else 0
            rules.add(if (accepting > 1) Rule.REPEATED else rule(accepting == 1))
        }
        shape.anyOf?.let { branches -> rules.add(rule(written.anyOfNull || accepting(branches, depth) > 0)) }
        val ref = shape.ref
        if (ref != null && resolver.isLocal(ref)) rules.add(target(ref, depth))
        // What an unread reference or keyword says of null is not known.
        val unread = !shape.isModelled || (ref != null && !resolver.isLocal(ref))
        val rest =
            when {
                Rule.DENIED in rules -> Rule.DENIED
                Rule.REPEATED in rules -> Rule.REPEATED
                Rule.GRANTED in rules -> Rule.GRANTED
                unread -> Rule.DENIED
                else -> Rule.UNRESTRICTED
            }
        val own = if (written.orNull && !rest.accepts) Rule.GRANTED else rest
        return when {
            !written.eitherNull -> own
            own.accepts -> Rule.REPEATED
            else -> Rule.GRANTED
        }
    }

    private fun rule(accepts: Boolean): Rule = if (accepts) Rule.GRANTED else Rule.DENIED

    private fun accepting(
        branches: List<SchemaShape>,
        depth: Int,
    ): Int = branches.count { of(it, depth + 1).accepts }

    private fun target(
        ref: String,
        depth: Int,
    ): Rule {
        known[ref]?.let { return it }
        // A schema that leads back to itself restricts null only by what else it says.
        if (!open.add(ref)) return Rule.UNRESTRICTED
        val rule = of(resolver.resolve(ref), depth + 1)
        open.remove(ref)
        known[ref] = rule
        return rule
    }

    private companion object {
        private const val MAX_DEPTH = 1000
    }
}
