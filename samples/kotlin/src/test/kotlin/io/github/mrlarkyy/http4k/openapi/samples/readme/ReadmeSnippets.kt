package io.github.mrlarkyy.http4k.openapi.samples.readme

/**
 * Compares the fenced code blocks of a Markdown document with their sources.
 *
 * The line above a block names its source: `<!-- snippet: samples/path#region -->`, where a region lies between the
 * `// snippet:start region` and `// snippet:end region` lines. Without `#region` the source is the whole file.
 */
internal object ReadmeSnippets {
    private val marker = Regex("""<!-- snippet: ([^#\s]+)(?:#(\S+))? -->""")

    /** One message for every block of [markdown] that is not equal to its source, read with [source]. */
    fun problems(
        markdown: String,
        source: (String) -> String?,
    ): List<String> {
        val lines = markdown.lines()
        val problems = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            if (!lines[index].trimStart().startsWith("```")) {
                index++
                continue
            }
            val length = lines.drop(index + 1).indexOfFirst { it.trim() == "```" }
            if (length < 0) {
                problems += "README line ${index + 1}: the block is not closed"
                break
            }
            val block = lines.subList(index + 1, index + 1 + length)
            problem(lines.getOrElse(index - 1) { "" }, block, index + 1, source)?.let { problems += it }
            index += length + 2
        }
        return problems
    }

    private fun problem(
        markerLine: String,
        block: List<String>,
        fenceLine: Int,
        source: (String) -> String?,
    ): String? {
        val match =
            marker.matchEntire(markerLine.trim()) ?: return "README line $fenceLine: the block has no snippet marker"
        val path = match.groupValues[1]
        val region = match.groupValues[2]
        val name = if (region.isEmpty()) path else "$path#$region"
        if (!path.startsWith("samples/") || ".." in path.split('/')) {
            return "README line $fenceLine: $name is not under samples/"
        }
        val text = source(path) ?: return "README line $fenceLine: $name does not exist"
        val expected =
            if (region.isEmpty()) {
                text.trimIndent().lines()
            } else {
                region(text.lines(), region)
                    ?: return "README line $fenceLine: $name needs exactly one start and one end line"
            }
        if (block == expected) return null
        val first = (0..block.size).first { block.getOrNull(it) != expected.getOrNull(it) }
        return "README line ${fenceLine + 1 + first}: differs from $name, line ${first + 1} of the snippet"
    }

    private fun region(
        lines: List<String>,
        region: String,
    ): List<String>? {
        val start = lines.indices.filter { lines[it].trim() == "// snippet:start $region" }.singleOrNull()
        val end = lines.indices.filter { lines[it].trim() == "// snippet:end $region" }.singleOrNull()
        if (start == null || end == null || end < start) return null
        return lines
            .subList(start + 1, end)
            .joinToString("\n")
            .trimIndent()
            .lines()
    }
}
