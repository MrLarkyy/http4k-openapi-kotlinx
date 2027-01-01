package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException

/**
 * The templated paths of the baseline by their segments, to find those that took the requests of an added path that is
 * more concrete. The work of all searches is bounded, and more of it fails the comparison.
 */
internal class PathTemplates(
    templates: Collection<String>,
) {
    /**
     * A [template] that covers a path, with the segment of that path for each parameter that is a whole segment, unless
     * the path has a parameter there too.
     */
    class Cover(
        val template: String,
        val arguments: Map<String, String>,
    )

    private class Segment(
        val prefix: String,
        val suffix: String,
    ) {
        val next = Node()
    }

    private class Node {
        val literals = HashMap<String, Node>()
        val templated = LinkedHashMap<String, Segment>()
        val paths = ArrayList<String>()
    }

    private val root = Node()
    private var steps = 0

    init {
        for (template in templates.sorted()) {
            var node = root
            for (segment in template.split('/')) {
                node =
                    if ('{' in segment) {
                        node.templated.getOrPut(unnamed(segment)) { Segment(prefix(segment), suffix(segment)) }.next
                    } else {
                        node.literals.getOrPut(segment, ::Node)
                    }
            }
            node.paths.add(template)
        }
    }

    /**
     * The templates that [path], which can have parameters itself, is one case of; not those that differ from it only by
     * the names of the parameters, which take the same requests.
     */
    fun covering(path: String): List<Cover> {
        val segments = path.split('/')
        var nodes = listOf(root)
        for (segment in segments) {
            val next = ArrayList<Node>()
            for (node in nodes) {
                step()
                node.literals[segment]?.let(next::add)
                for (templated in node.templated.values) {
                    step()
                    val fits =
                        segment.length > templated.prefix.length + templated.suffix.length &&
                            segment.startsWith(templated.prefix) && segment.endsWith(templated.suffix)
                    if (fits) next.add(templated.next)
                }
            }
            nodes = next
        }
        val own = segments.map(::unnamed)
        return nodes.flatMap { it.paths }.mapNotNull { template ->
            step()
            val covering = template.split('/')
            if (covering.map(::unnamed) == own) null else Cover(template, arguments(covering, segments))
        }
    }

    private fun prefix(segment: String): String = segment.substringBefore('{')

    private fun suffix(segment: String): String = segment.substringAfterLast('}', "")

    /** The [segment] of a path without the names of its parameters. */
    private fun unnamed(segment: String): String = if ('{' in segment) "${prefix(segment)}{}${suffix(segment)}" else segment

    private fun arguments(
        template: List<String>,
        path: List<String>,
    ): Map<String, String> {
        val arguments = HashMap<String, String>()
        template.forEachIndexed { index, segment ->
            val name = segment.removeSurrounding("{", "}")
            if (name != segment && '{' !in name && '{' !in path[index]) arguments[name] = path[index]
        }
        return arguments
    }

    private fun step() {
        if (++steps > MAX_STEPS) {
            throw DocumentException(
                "Cannot compare the OpenAPI documents: matching the added paths against the templated paths of the " +
                    "baseline needs more than $MAX_STEPS steps",
            )
        }
    }

    private companion object {
        private const val MAX_STEPS = 100_000
    }
}
