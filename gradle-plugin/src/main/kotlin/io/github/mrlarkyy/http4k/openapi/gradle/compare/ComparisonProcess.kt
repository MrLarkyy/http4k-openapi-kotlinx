package io.github.mrlarkyy.http4k.openapi.gradle.compare

import org.gradle.api.GradleException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Compares two documents in a JVM of its own with limited memory and time. A baseline is untrusted input, and a small one
 * can ask for any amount of work, which must not take the Gradle daemon down.
 */
internal class ComparisonProcess(
    /** Holds the files of the process and nothing else. */
    private val directory: File,
    private val maxHeapMegabytes: Int = 2048,
    private val timeLimit: Duration = Duration.ofMinutes(2),
) {
    fun compare(
        baseline: File,
        document: File,
    ): ComparisonReport {
        val report = directory.resolve(ComparisonMain.REPORT)
        val failure = directory.resolve(ComparisonMain.FAILURE)
        val output = directory.resolve("output.txt")
        // Nothing of an earlier run may pass for the result of this one.
        val changes = directory.resolve(ComparisonMain.CHANGES)
        listOf(report, changes, failure, output).forEach { Files.deleteIfExists(it.toPath()) }
        val paths = listOf(baseline, document).joinToString(ComparisonMain.SEPARATOR.toString()) { it.absolutePath }
        directory.resolve(ComparisonMain.DOCUMENTS).writeText(paths)
        copyChecker()

        val exitCode = run(output)

        val stopped = "The comparison with the OpenAPI baseline $baseline was stopped: it needs more than the limit of"
        return when {
            exitCode == null || exitCode == ComparisonMain.TIMED_OUT -> {
                throw GradleException("$stopped ${timeLimit.toMillis()} ms")
            }

            exitCode == OUT_OF_MEMORY -> {
                throw GradleException("$stopped $maxHeapMegabytes MiB of memory")
            }

            exitCode == 0 && failure.isFile -> {
                throw GradleException(failure.readText())
            }

            exitCode == 0 && report.isFile -> {
                ComparisonReport.read(report)
            }

            else -> {
                throw GradleException(
                    "The comparison with the OpenAPI baseline $baseline failed: its JVM exited with code $exitCode\n" +
                        start(output),
                )
            }
        }
    }

    /** The exit code, or `null` when the process was stopped at the time limit. */
    private fun run(output: File): Int? {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val builder =
            ProcessBuilder(
                java,
                "-Xmx${maxHeapMegabytes}m",
                // Unlike the other collectors it gives up when hardly any memory is left, instead of slowing down.
                "-XX:+UseParallelGC",
                "-XX:+ExitOnOutOfMemoryError",
                "-cp",
                CHECKER,
                ComparisonMain::class.java.name,
                timeLimit.toMillis().toString(),
            )
        // They could change the limits.
        builder.environment().keys.removeAll(setOf("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"))
        val process =
            builder
                .directory(directory)
                .redirectErrorStream(true)
                .redirectOutput(output)
                .start()
        try {
            return if (process.waitFor(timeLimit.toMillis(), TimeUnit.MILLISECONDS)) process.exitValue() else null
        } finally {
            // Also when Gradle cancels the task, which interrupts the wait.
            if (process.isAlive) process.destroyForcibly().waitFor()
        }
    }

    private fun copyChecker() {
        val resource =
            checkNotNull(ComparisonProcess::class.java.getResourceAsStream(CHECKER)) {
                "$CHECKER is missing from the plugin"
            }
        resource.use { Files.copy(it, directory.resolve(CHECKER).toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun start(output: File): String {
        val buffer = CharArray(MAX_OUTPUT_LENGTH)
        val length = output.reader().use { it.read(buffer) }
        return buffer.concatToString(0, length.coerceAtLeast(0))
    }

    private companion object {
        private const val CHECKER = "checker.jar"
        private const val MAX_OUTPUT_LENGTH = 2000

        /** The exit code of a JVM with `-XX:+ExitOnOutOfMemoryError`. */
        private const val OUT_OF_MEMORY = 3
    }
}
