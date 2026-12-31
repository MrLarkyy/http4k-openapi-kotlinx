package io.github.mrlarkyy.http4k.openapi.samples.readme

/**
 * Compares the code blocks of a Markdown document with their sources.
 *
 * The line above a fenced block names its source: `<!-- snippet: samples/path#region -->`, where a region lies between
 * the `// snippet:start region` and `// snippet:end region` lines. Without `#region` the source is the whole file.
 * An indented code block cannot name a source, so every line outside a fenced block that is indented like one after a
 * blank line, a heading or a block is reported, also inside a list item or a blockquote.
 */
internal object ReadmeSnippets {
    private val marker = Regex("""<!-- snippet: ([^#\s]+)(?:#(\S+))? -->""")
    private val quoteMarkers = Regex("""^( {0,3}> ?)+""")

    /** One message for every block of [markdown] that is not equal to its source, read with [source]. */
    fun problems(
        markdown: String,
        source: (String) -> String?,
    ): List<String> {
        val lines = markdown.lines()
        val problems = mutableListOf<String>()
        var index = 0
        // True where an indented line starts a code block instead of continuing a paragraph.
        var atBlockStart = true
        while (index < lines.size) {
            val line = unquoted(lines[index])
            if (line.isBlank()) {
                atBlockStart = true
                index++
                continue
            }
            if (atBlockStart && isIndented(line)) {
                problems += "README line ${index + 1}: indented code block, use a fenced block with a snippet marker"
                while (index < lines.size && unquoted(lines[index]).let { it.isBlank() || isIndented(it) }) index++
                continue
            }
            val fence = fenceOf(line)
            if (fence == null) {
                atBlockStart = line.startsWith("#")
                index++
                continue
            }
            val quoted = line != lines[index]
            val length = lines.drop(index + 1).indexOfFirst { closes(if (quoted) unquoted(it) else it, fence) }
            if (length < 0) {
                problems += "README line ${index + 1}: the block is not closed"
                break
            }
            val block = lines.subList(index + 1, index + 1 + length)
            problem(lines.getOrElse(index - 1) { "" }, block, index + 1, source)?.let { problems += it }
            atBlockStart = true
            index += length + 2
        }
        return problems
    }

    /** [line] without the markers of the blockquotes it is in. */
    private fun unquoted(line: String): String = line.replaceFirst(quoteMarkers, "")

    private fun isIndented(line: String): Boolean {
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        return line.startsWith("    ") || '\t' in indent
    }

    /** The run of backticks or tildes that opens a fenced block on [line], if it opens one. */
    private fun fenceOf(line: String): String? {
        val text = line.trimStart()
        return text.takeWhile { it == text.first() }.takeIf { it.length >= 3 && it.first() in "`~" }
    }

    private fun closes(
        line: String,
        fence: String,
    ): Boolean {
        val text = line.trim()
        return text.startsWith(fence) && text.all { it == fence.first() }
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
