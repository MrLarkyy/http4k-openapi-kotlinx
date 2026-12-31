package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import io.github.mrlarkyy.http4k.openapi.gradle.internal.OpenApiDocument
import java.io.File

/**
 * Entry point of the JVM that [ComparisonProcess] starts. The paths of the two documents and the result are in files
 * with fixed names in the working directory: on Windows an argument cannot hold every path.
 */
internal object ComparisonMain {
    /** The baseline and the current document, separated by [SEPARATOR]. */
    const val DOCUMENTS: String = "documents.txt"

    /** The [ComparisonReport]. */
    const val REPORT: String = "report.txt"

    /** Why a document cannot be read or compared; written instead of the [REPORT]. */
    const val FAILURE: String = "failure.txt"

    /** No path can contain it. */
    const val SEPARATOR: Char = '\u0000'

    @JvmStatic
    fun main(args: Array<String>) {
        val (baseline, document) = File(DOCUMENTS).readText().split(SEPARATOR).map(::File)
        try {
            compare(baseline, document).write(File(REPORT))
        } catch (failed: DocumentException) {
            File(FAILURE).writeText(failed.message.orEmpty())
        }
    }

    private fun compare(
        baseline: File,
        document: File,
    ): ComparisonReport {
        val approved = OpenApiDocument.read(baseline)
        val generated = OpenApiDocument.read(document)
        return try {
            ComparisonReport.of(OpenApiComparison(approved.root, generated.root).compare())
        } catch (failed: DocumentException) {
            val reason = ComparisonReport.printable(failed.message.orEmpty())
            throw DocumentException("$reason (baseline $baseline, generated $document)", failed)
        }
    }
}
