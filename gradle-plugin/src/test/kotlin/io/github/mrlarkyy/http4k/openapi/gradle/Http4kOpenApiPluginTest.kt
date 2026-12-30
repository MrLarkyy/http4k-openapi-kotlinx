package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

class Http4kOpenApiPluginTest {
    @TestFactory
    fun `the applied plugin runs generateOpenApi on every supported Gradle end`(): List<DynamicTest> =
        listOf(
            "lowest" to requireNotNull(System.getProperty("h4oa.gradle.lowest")) { "h4oa.gradle.lowest is not set" },
            "current" to null,
        ).map { (name, gradleVersion) ->
            dynamicTest("$name Gradle") {
                TestBuild(gradleVersion).use { build ->
                    val result = build.build("generateOpenApi")

                    // A task without an action is reported as up to date.
                    assertEquals(TaskOutcome.UP_TO_DATE, result.task(":generateOpenApi")?.outcome)
                }
            }
        }
}
