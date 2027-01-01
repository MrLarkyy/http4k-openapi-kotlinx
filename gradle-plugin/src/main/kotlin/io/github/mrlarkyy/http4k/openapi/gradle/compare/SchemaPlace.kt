package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * The JSON pointers of the [shape] of a schema, which is at [outer] in its document, and of what it says, as they are
 * written there. They may lead through a `$ref`.
 */
internal class SchemaPlace(
    /** Where the schema itself is, with every composition of one branch around what it says. */
    val outer: String,
    private val shape: SchemaShape,
) {
    /** Where the keywords of the schema are: in the only branch of a composition when it stands for that one. */
    val inner: String = outer + shape.written.way

    /** The schema [by] that has a keyword, which is at [pointer]. */
    private class Holder(
        val pointer: String,
        val by: SchemaShape,
    )

    /** Where the [keyword] is by the name that [SchemaShape.says] knows it by; `null` when the schema lacks it. */
    fun keyword(keyword: String): String? {
        val holder = holder(keyword) { it.says(keyword) } ?: return null
        if (holder.by.written.isNoSchema) return holder.pointer
        // A bound is asked for only where it stands beside a `$ref`, so in 3.1, which has a keyword for the exclusive ones.
        val written =
            when {
                keyword in holder.by.other -> keyword
                keyword == "type" -> holder.by.written.typeAs
                keyword == "enum" && holder.by.written.isConstant -> "const"
                keyword == "minimum" && holder.by.lower?.exclusive == true -> "exclusiveMinimum"
                keyword == "maximum" && holder.by.upper?.exclusive == true -> "exclusiveMaximum"
                else -> keyword
            }
        return "${holder.pointer}/${escaped(written)}"
    }

    /** Where the schema of the property [name] is; `null` without one. */
    fun property(name: String): String? =
        holder("properties") { name in it.properties }?.let { "${it.pointer}/properties/${escaped(name)}" }

    /** Where the branch at [index] of the [keyword] in the shape is, which leaves out those for null alone. */
    fun branch(
        keyword: String,
        index: Int,
    ): String {
        if (keyword == "allOf") return member(index)
        val holder = holder(keyword) { it.says(keyword) } ?: Holder(inner, shape)
        val written = holder.by.written
        val places = if (keyword == "oneOf") written.oneOfAt else written.anyOfAt
        return "${holder.pointer}/$keyword/${places.getOrElse(index) { index }}"
    }

    private fun member(index: Int): String {
        if (shape.written.isOnlyMember) return outer
        var own = index
        // Of joined schemas the members of the last one come first.
        for (part in shape.written.parts.asReversed()) {
            if (own < part.shape.allOf.size) {
                return "${holder("allOf") { it === part.shape }?.pointer ?: inner}/allOf/$own"
            }
            own -= part.shape.allOf.size
        }
        return "$inner/allOf/$own"
    }

    /**
     * What has a [keyword] as [holds] tells. What a reference led to is reached through it, unless something on the way
     * has the same keyword or is written as a composition of one branch: then it is named by the reference.
     */
    private fun holder(
        keyword: String,
        holds: (SchemaShape) -> Boolean,
    ): Holder? {
        val parts = shape.written.parts
        if (parts.isEmpty()) return Holder(inner, shape).takeIf { holds(shape) }
        var isReached = true
        for (part in parts) {
            val way = part.shape.written.way
            if (part.ref != null && way.isNotEmpty()) isReached = false
            if (holds(part.shape)) {
                val pointer = if (isReached || part.ref == null) inner else of(part.ref) + way
                return Holder(pointer, part.shape)
            }
            if (part.shape.says(keyword)) isReached = false
        }
        return null
    }

    internal companion object {
        /** The pointer to what [ref] refers to; its `#` keeps what is appended apart from the path of a URI. */
        fun of(ref: String): String = if ('#' in ref) ref else "$ref#"

        fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")
    }
}
