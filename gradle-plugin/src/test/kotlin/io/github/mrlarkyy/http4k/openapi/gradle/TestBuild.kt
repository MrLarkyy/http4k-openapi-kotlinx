package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files

/** A temporary build that applies the plugin under test; [gradleVersion] null means the Gradle running the tests. */
internal class TestBuild(
    private val gradleVersion: String? = null,
) : AutoCloseable {
    private val directory: File = Files.createTempDirectory("http4k-openapi").toFile()

    init {
        directory.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        directory.resolve("build.gradle.kts").writeText("plugins { id(\"io.github.mrlarkyy.http4k-openapi\") }\n")
    }

    fun build(vararg arguments: String): BuildResult {
        val runner =
            GradleRunner
                .create()
                .withProjectDir(directory)
                .withPluginClasspath()
                .withArguments(*arguments, "--stacktrace")
        gradleVersion?.let { runner.withGradleVersion(it) }
        return runner.build()
    }

    override fun close() {
        directory.deleteRecursively()
    }
}
