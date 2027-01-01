package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import io.github.mrlarkyy.http4k.openapi.gradle.internal.OpenApiDocument
import java.io.File
import kotlin.concurrent.thread

/**
 * Entry point of the JVM that [ComparisonProcess] starts. The paths of the two documents and the result are in files
 * with fixed names in the working directory: on Windows an argument cannot hold every path.
 */
internal object ComparisonMain {
    /** The baseline and the current document, separated by [SEPARATOR]. */
    const val DOCUMENTS: String = "documents.txt"

    /** The [ComparisonReport]. */
    const val REPORT: String = "report.txt"

    /** The [ChangeReport], written before the [REPORT]. */
    const val CHANGES: String = "changes.txt"

    /** Why a document cannot be read or compared; written instead of the [REPORT]. */
    const val FAILURE: String = "failure.txt"

    /** No path can contain it. */
    const val SEPARATOR: Char = '\u0000'

    /** The exit code when the time limit was reached. */
    const val TIMED_OUT: Int = 4

    /** The only argument is the time limit in milliseconds. */
    @JvmStatic
    fun main(args: Array<String>) {
        stopAfter(args.single().toLong())
        val (baseline, document) = File(DOCUMENTS).readText().split(SEPARATOR).map(::File)
        try {
            compare(baseline, document).write(File(REPORT))
        } catch (failed: DocumentException) {
            File(FAILURE).writeText(failed.message.orEmpty())
        }
    }

    /** [ComparisonProcess] stops this JVM at the limit too, but not when the Gradle daemon was killed. */
    private fun stopAfter(milliseconds: Long) {
        thread(isDaemon = true, name = "time limit") {
            Thread.sleep(milliseconds)
            Runtime.getRuntime().halt(TIMED_OUT)
        }
    }

    private fun compare(
        baseline: File,
        document: File,
    ): ComparisonReport {
        val approved = OpenApiDocument.read(baseline)
        val generated = OpenApiDocument.read(document)
        return try {
            // Equal documents pass, also ones that the comparison itself would reject.
            val found =
                if (approved.root == generated.root) emptyList() else OpenApiComparison(approved.root, generated.root).compare()
            // Both reports list the same changes.
            val changes = ReportedChanges.of(found, approved.root, generated.root)
            ChangeReport.write(File(CHANGES), changes, approved.root, generated.root)
            ComparisonReport.of(changes)
        } catch (failed: DocumentException) {
            val reason = ComparisonReport.printable(failed.message.orEmpty())
            throw DocumentException("$reason (baseline $baseline, generated $document)", failed)
        }
    }
}
