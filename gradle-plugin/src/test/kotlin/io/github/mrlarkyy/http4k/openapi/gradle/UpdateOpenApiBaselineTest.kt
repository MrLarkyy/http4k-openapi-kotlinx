package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    private fun onGradleEnds(scenario: (TestBuild) -> Unit): List<DynamicTest> =
        listOf(
            "lowest" to requireNotNull(System.getProperty("h4oa.gradle.lowest")),
            "current" to null,
        ).map { (name, gradleVersion) ->
            dynamicTest("$name Gradle") { TestBuild(gradleVersion).use(scenario) }
        }

    private companion object {
        const val BASELINE = "openapi/baseline.json"
        const val OLD = """{"openapi":"3.1.0","paths":{"/gone":{}}}"""
    }
}
