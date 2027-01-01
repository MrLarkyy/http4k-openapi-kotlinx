package io.github.mrlarkyy.http4k.openapi.gradle

import io.github.mrlarkyy.http4k.openapi.gradle.compare.ComparisonMain
import io.github.mrlarkyy.http4k.openapi.gradle.compare.ComparisonProcess
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.nio.file.Files

/**
 * Fails when the generated document has a change that can break a client of the approved one, and lists the changes, up
 * to 1000 of each kind. Registered as `checkOpenApi` and run by `check`; see [Http4kOpenApiExtension] for the baseline.
 * A task of this type that is registered by hand needs all its file properties, [reportFile] included.
 *
 * The [reportFile] lists every difference between the two documents with its JSON pointer, under `Breaking`,
 * `Not compared` and `Compatible`. A difference that the comparison does not judge at its place is under
 * `Not compared`. It is written whether the task passes or fails, holds up to 64 MiB, and is removed when the documents
 * cannot be compared.
 *
 * A change is listed once, in the log and in the report. One that the comparison finds in more than one way, for a
 * request and a response that use one schema or through two references to it, is in the strictest class found for it.
 * A change that is compatible where the comparison reads it is listed as not compared when a part that is not compared
 * refers to its place, such as a callback, a response header or the `operationRef` of a link, and while a reference is
 * not followed. The `operationRef` of a link to another document is such a reference, but does not fail the task.
 *
 * A removed property is breaking in a request as well as in a response: a strict server rejects a request property it no
 * longer knows and a lenient one drops it. Accept the removal with `updateOpenApiBaseline`
 * ([UpdateOpenApiBaselineTask]).
 *
 * Schemas are read by the OpenAPI version of their document. These fail the task as well: a schema that no longer
 * accepts null; `nullable` or a boolean exclusive bound left in a document that moves from 3.0 to 3.1; keywords beside a
 * `$ref` that 3.0 ignores or that conflict with its target; a changed `xml` object; a property added where
 * `additionalProperties` gives it another meaning; any change in or below a schema with a keyword that the comparison
 * does not model, such as `patternProperties`, `unevaluatedProperties` or `not`, or whose own keywords, `$ref`, `allOf`
 * members and unions name one property twice or restrict each other's by `additionalProperties`; an `allOf` member
 * removed from a request when it, or a schema it refers to, declares a property; an `allOf` member removed from a request
 * or added to a response when it, or a schema it refers to, does something else than declare properties, restrict values
 * or annotate them, such as name an XML element; a property that moves from one of these parts to another; a required
 * response property without a schema becoming optional; a `oneOf` branch added to a request or removed from a response
 * that may share values with another; a status, media type or path that contradicts the range, default or path template
 * which covered it, where what it lacks of that one is listed at that one; a `3XX` or default response removed where the
 * baseline declares no `2XX`; a changed `encoding`; and a changed list that holds a parameter or a server URL twice.
 *
 * A change that cannot be classified counts as breaking. Callbacks, webhooks, response headers and links, server
 * variables, security scheme flows, `operationId` and other members the comparison does not know are only listed as not
 * compared and do not fail the task. Removing a security scheme does fail it while a `security` of the generated document
 * still names the scheme, also one of a callback or webhook. Descriptions, examples, defaults, tags, `deprecated` and
 * `x-` extensions are ignored.
 *
 * A `$ref` is followed within its document, also when it names a schema there by its `$id`. One to anything else is never
 * opened.
 *
 * Limitation: while the baseline or the generated document holds a reference that is not followed, where OpenAPI gives
 * it a meaning or in what a local reference leads to, every difference between the two fails the task until the baseline
 * is updated, even a new description. Only the texts of `info` are left out: its title, summary, description, terms of
 * service and version. Such a reference may lead to any other part of the document, so the change cannot be classified.
 * It is a `$ref` to another document, to `#`, through `$self` or by an `$id` written in another way, any `$dynamicRef` or
 * `$recursiveRef`, a `security` that names a scheme by a URI, and a `discriminator` that has no `oneOf` or `anyOf` beside
 * it or whose `mapping` or `defaultMapping` names a schema that is not one of their `$ref`s.
 *
 * Limitation: a change inside a branch of a `oneOf` without a `discriminator` keeps its class, although it can alter
 * which branch a value matches: a branch that is widened until it overlaps another one is listed as compatible.
 *
 * The comparison runs in a JVM of its own, limited to 2 GiB of heap and 2 minutes; the task fails at either limit.
 */
@DisableCachingByDefault(because = "A result from the cache would not list the changes in the log")
public abstract class CheckOpenApiTask : DefaultTask() {
    // Not an InputFile: a missing baseline has to reach the action, which says what to commit.

    /** The approved document. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val baselineFile: RegularFileProperty

    /** The generated document. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val documentFile: RegularFileProperty

    /**
     * Where all differences are listed, `build/reports/openapi/changes.txt` for `checkOpenApi`. Another file than the
     * [baselineFile] and the [documentFile].
     */
    @get:OutputFile
    public abstract val reportFile: RegularFileProperty

    /** Compares the documents. */
    @TaskAction
    protected fun check() {
        val baseline = baselineFile.get().asFile
        val document = documentFile.get().asFile
        val changes = reportFile.get().asFile
        requireOwnFile(changes, baseline, document)
        // A report of an earlier run must not pass for one of this run.
        Files.deleteIfExists(changes.toPath())
        if (!baseline.isFile) {
            throw GradleException(
                "There is no OpenAPI baseline at $baseline. Run updateOpenApiBaseline to create it from the " +
                    "generated document, then commit the file.",
            )
        }
        if (document.isFile && Files.isSameFile(baseline.toPath(), document.toPath())) {
            throw GradleException(
                "The OpenAPI baseline and the generated document are the same file, $baseline, so no change could be " +
                    "found. Set http4kOpenApi.baselineFile or http4kOpenApi.outputFile to another file.",
            )
        }
        val report = ComparisonProcess(temporaryDir).compare(baseline, document)
        temporaryDir.resolve(ComparisonMain.CHANGES).copyTo(changes, overwrite = true)
        (report.lines + leftOut(report.total - report.lines.size)).forEach { logger.lifecycle(it) }
        logger.lifecycle("All differences are listed in $changes")
        if (report.totalBreaking > 0) {
            val breaking = report.breaking
            throw GradleException(
                "The OpenAPI document $document has ${report.totalBreaking} breaking change(s) against $baseline:\n" +
                    (breaking + leftOut(report.totalBreaking - breaking.size)).joinToString("\n") +
                    "\nAll differences are listed in $changes",
            )
        }
    }

    /** The report is deleted and written, which must not happen to a compared document. */
    private fun requireOwnFile(
        report: File,
        vararg compared: File,
    ) {
        val taken = compared.firstOrNull { it.isFile && report.isFile && Files.isSameFile(it.toPath(), report.toPath()) }
        if (taken != null) {
            throw GradleException(
                "The OpenAPI change report would replace a compared document, $taken. Set http4kOpenApi.reportFile to " +
                    "another file.",
            )
        }
    }

    private fun leftOut(count: Int): List<String> = if (count > 0) listOf("and $count more not listed here") else emptyList()
}
