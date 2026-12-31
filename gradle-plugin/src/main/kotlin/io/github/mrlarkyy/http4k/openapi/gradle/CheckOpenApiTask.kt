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

/**
 * Fails when the generated document has a change that can break a client of the approved one, and lists every change.
 * Registered as `checkOpenApi` and run by `check`; see [Http4kOpenApiExtension] for the baseline.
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
        val approved = OpenApiDocument.read(baseline)
        val generated = OpenApiDocument.read(document)
        val changes =
            try {
                OpenApiComparison(approved.root, generated.root).compare()
            } catch (failed: GradleException) {
                throw GradleException("${failed.message} (baseline $baseline, generated $document)", failed)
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

    private fun line(change: Change): String = "${change.severity} ${change.pointer}: ${change.message}"
}
