package io.github.mrlarkyy.http4k.openapi.gradle

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import io.github.mrlarkyy.http4k.openapi.gradle.internal.OpenApiDocument
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject

/**
 * Writes the OpenAPI document of an http4k contract. The contract code runs in a JVM of its own, never in the Gradle
 * daemon. Its working directory is the project directory. Registered as `generateOpenApi`; see [Http4kOpenApiExtension]
 * for the meaning of the properties.
 *
 * The task's inputs are its properties. Environment variables, system properties and project files that the contract
 * reads are not among them, so a change of one alone leaves the task up to date or takes an earlier document from the
 * build cache. Declare each with `inputs.property` or `inputs.file` on the task.
 */
@CacheableTask
public abstract class GenerateOpenApiTask : DefaultTask() {
    /** Classpath of the contract. */
    @get:Classpath
    public abstract val runtimeClasspath: ConfigurableFileCollection

    /** Fully qualified name of the function that returns the contract's handler. */
    @get:Input
    public abstract val contractProvider: Property<String>

    /** The contract's `descriptionPath`. */
    @get:Input
    public abstract val documentPath: Property<String>

    /** Java of the forked JVM; the toolchain of the project by default. */
    @get:Nested
    public abstract val javaLauncher: Property<JavaLauncher>

    /** The generated document. */
    @get:OutputFile
    public abstract val outputFile: RegularFileProperty

    /** Starts the forked JVM. */
    @get:Inject
    protected abstract val execOperations: ExecOperations

    /** Locates the project directory, which is no input: the same project elsewhere gets the same document. */
    @get:Inject
    protected abstract val projectLayout: ProjectLayout

    /** Generates the document. */
    @TaskAction
    protected fun generate() {
        val provider = contractProvider.get()
        val output = outputFile.get().asFile
        val document = temporaryDir.resolve("document.json")
        val failure = temporaryDir.resolve("failure.txt")
        val trace = temporaryDir.resolve("stacktrace.txt")
        // Nothing of an earlier run may pass for the result of this one.
        listOf(output, document, failure, trace).forEach { Files.deleteIfExists(it.toPath()) }

        val exitCode = run(provider, copyRunner())

        if (trace.isFile) logger.error(trace.readText())
        if (failure.isFile) throw failed(provider, failure.readText())
        if (exitCode != 0 || !document.isFile) {
            throw failed(provider, "the forked JVM exited with code $exitCode without writing a document")
        }
        val generated =
            try {
                OpenApiDocument.read(document)
            } catch (invalid: DocumentException) {
                throw GradleException("Contract provider '$provider' failed: ${invalid.message}", invalid)
            }
        output.writeText(generated.pretty())
    }

    private fun run(
        provider: String,
        runner: File,
    ): Int =
        execOperations
            .javaexec { spec ->
                spec.executable(javaLauncher.get().executablePath.asFile)
                spec.classpath(runtimeClasspath, runner)
                spec.mainClass.set("io.github.mrlarkyy.http4k.openapi.gradle.runner.RunnerMain")
                spec.args(provider, documentPath.get())
                spec.workingDir = projectLayout.projectDirectory.asFile
                // Where the runner leaves its results. On Windows an argument cannot hold every path.
                spec.standardInput = temporaryDir.absolutePath.byteInputStream()
                spec.isIgnoreExitValue = true
            }.exitValue

    private fun copyRunner(): File {
        val runner = temporaryDir.resolve("runner.jar")
        val resource =
            checkNotNull(GenerateOpenApiTask::class.java.getResourceAsStream("runner.jar")) {
                "runner.jar is missing from the plugin"
            }
        resource.use { Files.copy(it, runner.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        return runner
    }

    private fun failed(
        provider: String,
        reason: String,
    ): GradleException = GradleException("Contract provider '$provider' failed: $reason")
}
