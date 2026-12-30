package io.github.mrlarkyy.http4k.openapi.build

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains

class ReferenceModuleConventionTest {
    private lateinit var root: File

    @BeforeTest
    fun createRoot() {
        root = Files.createTempDirectory("reference-module").toFile()
    }

    @AfterTest
    fun deleteRoot() {
        root.deleteRecursively()
    }

    @Test
    fun `applying maven-publish to a reference module fails the build`() {
        writeSettings()
        File(root, "build.gradle").writeText("plugins { id 'h4oa.reference-module'; id 'maven-publish' }\n")

        val failure = runner("help").buildAndFail()

        assertContains(failure.output, "reference modules are never published")
    }

    @Test
    fun `a library module depending on a reference module fails its check`() {
        writeSettings("include 'library', 'domain'")
        module("domain", "plugins { id 'h4oa.reference-module' }")
        module(
            "library",
            """
            plugins { id 'h4oa.kotlin-library' }
            h4oaLibrary { artifactId = 'library' }
            dependencies { implementation project(':domain') }
            """.trimIndent(),
        )

        val failure = runner(":library:checkNoReferenceService").buildAndFail()

        assertContains(failure.output, "library must not depend on io.github.mrlarkyy.reference-service")
    }

    private fun writeSettings(includes: String = "") {
        val catalog = File("../gradle/libs.versions.toml").canonicalFile.invariantSeparatorsPath
        File(root, "settings.gradle").writeText(
            """
            rootProject.name = 'probe'
            dependencyResolutionManagement {
                repositories { mavenCentral() }
                versionCatalogs { create('libs') { from(files('$catalog')) } }
            }
            $includes
            """.trimIndent(),
        )
    }

    private fun module(
        name: String,
        script: String,
    ) {
        val directory = File(root, name).apply { mkdirs() }
        File(directory, "build.gradle").writeText(script)
    }

    private fun runner(task: String) =
        GradleRunner
            .create()
            .withProjectDir(root)
            .withPluginClasspath()
            .withArguments(task, "--stacktrace")
}
