package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CheckOpenApiTest {
    @TestFactory
    fun `check fails on a breaking change and names it on every supported Gradle end`(): List<DynamicTest> =
        listOf(
            "lowest" to requireNotNull(System.getProperty("h4oa.gradle.lowest")),
            "current" to null,
        ).map { (name, gradleVersion) ->
            dynamicTest("$name Gradle") {
                TestBuild(gradleVersion).use { build ->
                    build.javaProvider("/items")
                    build.write(BASELINE, """{"openapi":"3.1.0","paths":{"/gone":{}}}""")

                    val result = build.buildAndFail("check")

                    assertEquals(TaskOutcome.FAILED, result.task(":checkOpenApi")?.outcome)
                    assertContains(result.output, "1 breaking change(s)")
                    assertContains(result.output, "BREAKING /paths/~1gone: path removed")
                }
            }
        }

    @Test
    fun `check passes on compatible changes and lists them`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{}}""")

            val result = build.build("check")

            assertEquals(TaskOutcome.SUCCESS, result.task(":checkOpenApi")?.outcome)
            assertContains(result.output, "COMPATIBLE /paths/~1items: path added")
        }
    }

    @Test
    fun `a control character in a document key is not logged`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{"/gone\u001b[2J":{}}}""")

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "BREAKING /paths/~1gone[2J: path removed")
        }
    }

    @Test
    fun `a baseline that is the generated document fails instead of passing`() {
        TestBuild().use { build ->
            build.sample(
                "sample.SampleContractsKt.api",
                configuration = """outputFile.set(layout.projectDirectory.file("$BASELINE"))""",
            )

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "are the same file")
        }
    }

    @TestFactory
    fun `an unusable baseline fails with the file and the reason`(): List<DynamicTest> {
        val dangling =
            """{"openapi":"3.1.0","paths":{"/items":{"post":{"responses":{"200":{"content":{"application/json":""" +
                """{"schema":{"${'$'}ref":"#/components/schemas/Nope"}}}}}}}}}"""
        return listOf(
            Triple("missing", null, "Copy the generated document"),
            Triple("oversized", " ".repeat(32 * 1024 * 1024 + 1), "it is larger than 33554432 bytes"),
            Triple("not JSON", "{", "it is not valid JSON"),
            Triple("too deep", "[".repeat(201) + "]".repeat(201), "it is nested more than 200 levels deep"),
            Triple("OpenAPI 2", """{"openapi":"2.0"}""", "its 'openapi' field is not a 3.0.x, 3.1.x or 3.2.x version"),
            Triple("control character in the version", """{"openapi":"\u001b[2J"}""", "x version but [2J"),
            Triple("dangling reference", dangling, "'#/components/schemas/Nope' in the baseline document has no target"),
        ).map { (name, baseline, reason) ->
            dynamicTest(name) {
                TestBuild().use { build ->
                    build.javaProvider("/items")
                    baseline?.let { build.write(BASELINE, it) }

                    val result = build.buildAndFail("checkOpenApi")

                    assertContains(result.output, "baseline.json")
                    assertContains(result.output, reason)
                }
            }
        }
    }

    private companion object {
        const val BASELINE = "openapi/baseline.json"
    }
}
