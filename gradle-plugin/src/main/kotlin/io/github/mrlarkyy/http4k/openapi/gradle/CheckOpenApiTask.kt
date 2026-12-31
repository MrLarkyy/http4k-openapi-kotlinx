package io.github.mrlarkyy.http4k.openapi.gradle

import io.github.mrlarkyy.http4k.openapi.gradle.compare.ComparisonProcess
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
 * Fails when the generated document has a change that can break a client of the approved one, and lists the changes, up
 * to 1000 of each kind. Registered as `checkOpenApi` and run by `check`; see [Http4kOpenApiExtension] for the baseline.
 *
 * A change that cannot be classified counts as breaking. Callbacks, webhooks, response headers and links, server
 * variables, security scheme flows, `operationId` and other members the comparison does not know are only listed as not
 * compared and do not fail the task. Removing a security scheme does fail it while a `security` of the generated document
 * still names the scheme, also one of a callback or webhook. Descriptions, examples, defaults, tags, `deprecated` and
 * `x-` extensions are ignored.
 *
 * A `$ref` is followed within its document, also when it names a schema there by its `$id`. One to anything else is never
 * opened and only compared by its text.
 *
 * An unchanged reference that is not followed may still lead to a component of the document, for example through `$self`,
 * by an `$id` written in another way or as a `$dynamicRef`; so may a `discriminator` without `oneOf` or `anyOf`. As soon
 * as a compared part has one, every changed or removed component that no followed `$ref` leads to is compared too, a
 * schema as part of both a request and a response. A change of a component that nothing uses can then fail the task. A
 * schema that a followed `$ref` does lead to is only compared for the use that `$ref` makes of it.
 *
 * The comparison runs in a JVM of its own, limited to 2 GiB of heap and 2 minutes; the task fails at either limit.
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
        val report = ComparisonProcess(temporaryDir).compare(baseline, document)
        (report.lines + leftOut(report.total - report.lines.size)).forEach { logger.lifecycle(it) }
        if (report.totalBreaking > 0) {
            val breaking = report.breaking
            throw GradleException(
                "The OpenAPI document $document has ${report.totalBreaking} breaking change(s) against $baseline:\n" +
                    (breaking + leftOut(report.totalBreaking - breaking.size)).joinToString("\n"),
            )
        }
    }

    private fun leftOut(count: Int): List<String> = if (count > 0) listOf("and $count more not listed here") else emptyList()
}
