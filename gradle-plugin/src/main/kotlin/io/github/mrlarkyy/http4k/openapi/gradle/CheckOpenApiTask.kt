package io.github.mrlarkyy.http4k.openapi.gradle

import io.github.mrlarkyy.http4k.openapi.gradle.compare.Change
import io.github.mrlarkyy.http4k.openapi.gradle.compare.ChangeSeverity
import io.github.mrlarkyy.http4k.openapi.gradle.compare.OpenApiComparison
import io.github.mrlarkyy.http4k.openapi.gradle.internal.OpenApiDocument
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.nio.file.Files

/**
 * Fails when the generated document has a change that can break a client of the approved one, and lists every change.
 * Registered as `checkOpenApi` and run by `check`; see [Http4kOpenApiExtension] for the baseline.
 *
 * A change that cannot be classified counts as breaking. Callbacks, webhooks, response headers and links, server
 * variables, security scheme flows, `operationId` and other members the comparison does not know are only listed as not
 * compared and do not fail the task. Removing a security scheme does fail it while a `security` of the generated document
 * still names the scheme, also one of a callback or webhook. Descriptions, examples, defaults, tags, `deprecated` and
 * `x-` extensions are ignored.
 *
 * A `$ref` is followed within its document, also when it names a schema there by its `$id`. One to anything else is never
 * opened and only compared by its text.
 */
@DisableCachingByDefault(because = "It has no output")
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

    init {
        outputs.upToDateWhen { true }
    }

    /** Compares the documents. */
    @TaskAction
    protected fun check() {
        val baseline = baselineFile.get().asFile
        val document = documentFile.get().asFile
        if (!baseline.isFile) {
            throw GradleException(
                "There is no OpenAPI baseline at $baseline. Copy the generated document $document there and commit it.",
            )
        }
        if (document.isFile && Files.isSameFile(baseline.toPath(), document.toPath())) {
            throw GradleException(
                "The OpenAPI baseline and the generated document are the same file, $baseline, so no change could be " +
                    "found. Set http4kOpenApi.baselineFile or http4kOpenApi.outputFile to another file.",
            )
        }
        val approved = OpenApiDocument.read(baseline)
        val generated = OpenApiDocument.read(document)
        val changes =
            try {
                OpenApiComparison(approved.root, generated.root).compare()
            } catch (failed: GradleException) {
                val reason = printable(failed.message.orEmpty())
                throw GradleException("$reason (baseline $baseline, generated $document)", failed)
            }
        changes.forEach { logger.lifecycle(line(it)) }
        val breaking = changes.filter { it.severity == ChangeSeverity.BREAKING }
        if (breaking.isNotEmpty()) {
            throw GradleException(
                "The OpenAPI document $document has ${breaking.size} breaking change(s) against $baseline:\n" +
                    breaking.joinToString("\n", transform = ::line),
            )
        }
    }

    private fun line(change: Change): String = printable("${change.severity} ${change.pointer}: ${change.message}")

    /** Keys and values of the documents end up in the log: no control characters, and no endless line. */
    private fun printable(text: String): String = text.take(MAX_LINE_LENGTH).filterNot { it.isISOControl() }

    private companion object {
        private const val MAX_LINE_LENGTH = 1000
    }
}
