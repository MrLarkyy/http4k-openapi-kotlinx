package io.github.mrlarkyy.http4k.openapi.gradle.compare

import java.io.File

/**
 * What a comparison found, as it goes to the log. Its size is limited, because a small document can have any number of
 * changes at pointers of any length; the counts are those of all changes.
 */
internal class ComparisonReport private constructor(
    val total: Int,
    val totalBreaking: Int,
    /** One line for each listed change. */
    val lines: List<String>,
) {
    /** The listed changes that are breaking. */
    val breaking: List<String> get() = lines.filter { it.startsWith("${ChangeSeverity.BREAKING} ") }

    fun write(file: File) = file.writeText((listOf("$total $totalBreaking") + lines).joinToString("\n"))

    internal companion object {
        private const val MAX_LISTED = 1000
        private const val MAX_LINE_LENGTH = 1000

        /** Lists the first [MAX_LISTED] changes of each severity, in their order. */
        fun of(changes: List<Change>): ComparisonReport {
            val counts = IntArray(ChangeSeverity.entries.size)
            val listed = changes.filter { ++counts[it.severity.ordinal] <= MAX_LISTED }
            return ComparisonReport(
                changes.size,
                counts[ChangeSeverity.BREAKING.ordinal],
                listed.map { printable("${it.severity} ${it.listedAt}: ${it.message}") },
            )
        }

        fun read(file: File): ComparisonReport {
            val lines = file.readLines()
            val (total, breaking) = lines.first().split(' ').map(String::toInt)
            return ComparisonReport(total, breaking, lines.drop(1))
        }

        /** Keys and values of the documents end up in the log: no control characters, and no endless line. */
        fun printable(text: String): String = text.take(MAX_LINE_LENGTH).filterNot { it.isISOControl() }
    }
}
