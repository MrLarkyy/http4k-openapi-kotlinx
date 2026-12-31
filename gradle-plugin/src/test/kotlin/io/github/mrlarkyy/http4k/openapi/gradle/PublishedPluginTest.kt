package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals

class PublishedPluginTest {
    @Test
    fun `the example build of the README works with the published plugin applied by its id`() {
        TestBuild(pluginFromClasspath = false).use { build ->
            build.copy(File(property("h4oa.example")))
            build.write(
                "init.gradle.kts",
                """
                beforeSettings {
                    pluginManagement.repositories {
                        maven { url = uri("${File(property("h4oa.repository")).toURI()}") }
                        gradlePluginPortal()
                    }
                }
                """.trimIndent(),
            )
            val committed = build.text(BASELINE)
            val options =
                arrayOf(
                    "--init-script",
                    "init.gradle.kts",
                    // The snapshot of an earlier run is cached for a day otherwise.
                    "--refresh-dependencies",
                    "-Dmaven.repo.local=${build.path("maven-local")}",
                    // A compiler daemon would outlive the test and hold files of the build.
                    "-Pkotlin.compiler.execution.strategy=in-process",
                )

            val checked = build.build("check", *options)
            val updated = build.build("updateOpenApiBaseline", *options)
            val environment = build.build("buildEnvironment", *options)

            assertEquals(TaskOutcome.SUCCESS, checked.task(":checkOpenApi")?.outcome)
            assertEquals(TaskOutcome.SUCCESS, updated.task(":updateOpenApiBaseline")?.outcome)
            assertEquals(committed, build.text(BASELINE))
            assertContains(environment.output, "io.github.mrlarkyy:http4k-openapi-gradle-plugin:")
        }
    }

    private fun property(name: String): String = requireNotNull(System.getProperty(name)) { "$name is not set" }

    private companion object {
        const val BASELINE = "openapi/baseline.json"
    }
}
