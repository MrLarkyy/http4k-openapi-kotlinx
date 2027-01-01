package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateOpenApiBaselineTest {
    @Test
    fun `check leaves a baseline that differs alone`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, OLD)

            val result = build.buildAndFail("check")

            assertNull(result.task(":updateOpenApiBaseline"))
            assertEquals(OLD, build.text(BASELINE))
        }
    }

    @TestFactory
    fun `check passes after an update of the same invocation on every supported Gradle end`(): List<DynamicTest> =
        onGradleEnds { build ->
            build.javaProvider("/items")

            // The check is asked for first, so only the ordering between the tasks puts the update before it. With more
            // than one worker the configuration cache runs both at once, and the update could win without that ordering.
            val result =
                build.build("checkOpenApi", "updateOpenApiBaseline", "--configuration-cache", "--max-workers=1")

            assertEquals(TaskOutcome.SUCCESS, result.task(":checkOpenApi")?.outcome)
            assertEquals(build.text("build/openapi/openapi.json"), build.text(BASELINE))
        }

    @TestFactory
    fun `a baseline among the resources is updated in a full build on every supported Gradle end`(): List<DynamicTest> =
        onGradleEnds { build ->
            val baseline = "src/main/resources/openapi/baseline.json"
            build.javaProvider("/items", """http4kOpenApi { baselineFile.set(file("$baseline")) }""")
            build.write(baseline, OLD)

            val result = build.build("updateOpenApiBaseline", "build")

            assertEquals(TaskOutcome.SUCCESS, result.task(":checkOpenApi")?.outcome)
            assertEquals(build.text("build/openapi/openapi.json"), build.text(baseline))
        }

    @TestFactory
    fun `an update through a linked baseline writes the file at the end and keeps the links`(): List<DynamicTest> =
        listOf<Pair<String, (TestBuild) -> List<String>>>(
            "dangling relative link" to { build ->
                build.symbolicLink(BASELINE, "../approved/api.json")
                listOf(BASELINE)
            },
            "dangling absolute link" to { build ->
                build.symbolicLink(BASELINE, build.path(APPROVED))
                listOf(BASELINE)
            },
            "chain of links to a missing file" to { build ->
                build.symbolicLink(BASELINE, "next.json")
                build.symbolicLink("openapi/next.json", "../approved/api.json")
                listOf(BASELINE, "openapi/next.json")
            },
            "link to an existing file" to { build ->
                build.write(APPROVED, OLD)
                build.symbolicLink(BASELINE, "../approved/api.json")
                listOf(BASELINE)
            },
        ).map { (name, arrange) ->
            dynamicTest(name) {
                TestBuild().use { build ->
                    build.javaProvider("/items")
                    val links = arrange(build)

                    build.build("updateOpenApiBaseline")

                    assertEquals(build.text("build/openapi/openapi.json"), build.text(APPROVED))
                    assertEquals(emptyList(), links.filterNot(build::isSymbolicLink))
                }
            }
        }

    @Test
    fun `an update of a baseline whose links form a loop fails and keeps them`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.symbolicLink(BASELINE, "other.json")
            build.symbolicLink("openapi/other.json", "baseline.json")

            val result = build.buildAndFail("updateOpenApiBaseline")

            assertContains(result.output, "${File(BASELINE).path} is a symbolic link that leads back to itself")
            assertTrue(build.isSymbolicLink(BASELINE))
            assertTrue(build.isSymbolicLink("openapi/other.json"))
        }
    }

    @Test
    fun `an update fails with the baseline named when a file is in the place of one of its folders`() {
        TestBuild().use { build ->
            build.javaProvider("/items", """http4kOpenApi { baselineFile.set(file("openapi/v1/baseline.json")) }""")
            build.write("openapi", OLD)

            val result = build.buildAndFail("updateOpenApiBaseline")

            assertContains(result.output, "Cannot create the folder of the OpenAPI baseline ")
            assertEquals(OLD, build.text("openapi"))
        }
    }

    private fun onGradleEnds(scenario: (TestBuild) -> Unit): List<DynamicTest> =
        listOf(
            "lowest" to requireNotNull(System.getProperty("h4oa.gradle.lowest")),
            "current" to null,
        ).map { (name, gradleVersion) ->
            dynamicTest("$name Gradle") { TestBuild(gradleVersion).use(scenario) }
        }

    private companion object {
        const val APPROVED = "approved/api.json"
        const val BASELINE = "openapi/baseline.json"
        const val OLD = """{"openapi":"3.1.0","paths":{"/gone":{}}}"""
    }
}
