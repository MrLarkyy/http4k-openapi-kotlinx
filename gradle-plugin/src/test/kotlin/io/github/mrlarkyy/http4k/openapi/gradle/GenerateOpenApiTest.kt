package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class GenerateOpenApiTest {
    @TestFactory
    fun `generateOpenApi writes the contract's document on every supported Gradle end`(): List<DynamicTest> =
        listOf(
            Triple("lowest", requireNotNull(System.getProperty("h4oa.gradle.lowest")), "lowest"),
            Triple("current", null, "newest"),
        ).map { (name, gradleVersion, http4k) ->
            dynamicTest("$name Gradle, $http4k http4k") {
                TestBuild(gradleVersion).use { build ->
                    build.sample(
                        "sample.SampleContractsKt.api",
                        http4k,
                        """outputFile.set(layout.buildDirectory.file("docs/api.json"))""",
                    )

                    build.build("generateOpenApi")

                    val document = "build/docs/api.json"
                    assertEquals(setOf("/items"), build.keys("paths", document = document))
                    assertEquals(setOf("Item"), build.keys("components", "schemas", document = document))
                }
            }
        }

    @Test
    fun `a second run with unchanged inputs is up to date`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.build("generateOpenApi")

            val result = build.build("generateOpenApi")

            assertEquals(TaskOutcome.UP_TO_DATE, result.task(":generateOpenApi")?.outcome)
        }
    }

    @Test
    fun `a changed source file is reflected in the next document`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.build("generateOpenApi")
            build.javaProvider("/added")

            build.build("generateOpenApi")

            assertEquals(setOf("/added"), build.keys("paths"))
        }
    }

    @Test
    fun `a failed run removes the document of the earlier one`() {
        TestBuild().use { build ->
            build.sample("sample.SampleContractsKt.api")
            build.build("generateOpenApi")
            build.sample("sample.SampleContractsKt.broken")

            build.buildAndFail("generateOpenApi")

            assertFalse(build.exists("build/openapi/openapi.json"))
        }
    }

    @TestFactory
    fun `an output file that is the baseline fails and leaves the approved document as it was`(): List<DynamicTest> {
        val sameOutput = """http4kOpenApi { outputFile.set(layout.projectDirectory.file("openapi/baseline.json")) }"""
        // The baseline of the check task alone is moved onto the default output.
        val sameTaskBaseline =
            """tasks.named<io.github.mrlarkyy.http4k.openapi.gradle.CheckOpenApiTask>("checkOpenApi") {
            |    baselineFile.set(layout.projectDirectory.file("openapi/baseline.json"))
            |}
            |$sameOutput
            """.trimMargin()
        return listOf(
            Triple("generateOpenApi", "generateOpenApi", sameOutput),
            Triple("check", "check", sameOutput),
            Triple("a baseline set on the task", "generateOpenApi", sameTaskBaseline),
        ).map { (name, task, script) ->
            dynamicTest(name) {
                TestBuild().use { build ->
                    build.javaProvider("/items")
                    build.build("generateOpenApi", "--build-cache")
                    build.write("openapi/baseline.json", "approved")
                    build.javaProvider("/items", script)

                    val result = build.buildAndFail(task, "--build-cache", "--configuration-cache")

                    assertContains(result.output, "are the same file")
                    assertEquals("approved", build.text("openapi/baseline.json"))
                }
            }
        }
    }

    @Test
    fun `the provider runs outside the Gradle daemon`() {
        TestBuild().use { build ->
            build.sample("sample.SampleContractsKt.processIdApi", configuration = "")
            build.write(
                "settings.gradle.kts",
                "rootProject.name = \"sample\"\nprintln(\"daemon=\" + ProcessHandle.current().pid())\n",
            )

            val result = build.build("generateOpenApi")

            val daemon =
                result.output
                    .substringAfter("daemon=")
                    .substringBefore('\n')
                    .trim()
            assertNotEquals(daemon.toLong(), build.title().toLong())
        }
    }

    @TestFactory
    fun `a provider that cannot deliver a document fails the build naming it and the reason`(): List<DynamicTest> =
        listOf(
            Triple("sample.SampleContractsKt.broken", "", "$ILLEGAL_STATE: the sample contract is broken"),
            Triple("sample.Missing.api", "", "$ILLEGAL_ARGUMENT: class sample.Missing is not on the runtime classpath"),
            Triple(
                "sample.SampleContractsKt.missing",
                "",
                "$ILLEGAL_ARGUMENT: class sample.SampleContractsKt has no public function missing",
            ),
            Triple(
                "sample.SampleContractsKt.wrongType",
                "",
                "$ILLEGAL_ARGUMENT: the function returned java.lang.String, not an HttpHandler",
            ),
            Triple(
                "sample.SampleContractsKt.api",
                """documentPath.set("/nowhere")""",
                "$ILLEGAL_STATE: GET /nowhere answered 404",
            ),
            Triple("sample.SampleContractsKt.exiting", "", "the forked JVM exited with code 0 without writing a document"),
        ).map { (provider, configuration, reason) ->
            dynamicTest("$provider $configuration") {
                TestBuild().use { build ->
                    build.sample(provider, configuration = configuration)

                    val result = build.buildAndFail("generateOpenApi")

                    // In one piece: the stack trace of the forked JVM holds the reason too.
                    assertContains(result.output, "Contract provider '$provider' failed: $reason")
                }
            }
        }

    @Test
    fun `a failing provider's stack trace is logged`() {
        TestBuild().use { build ->
            build.sample("sample.SampleContractsKt.broken")

            val result = build.buildAndFail("generateOpenApi")

            assertContains(result.output, "at sample.SampleContractsKt.broken")
        }
    }

    @Test
    fun `an endless stack trace of the provider is cut in the log`() {
        TestBuild().use { build ->
            build.sample("sample.SampleContractsKt.verbose")

            val result = build.buildAndFail("generateOpenApi")

            assertContains(result.output, "x".repeat(10_000))
            assertFalse(result.output.contains("x".repeat(20_000)))
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a thread left behind by the provider does not hang the build`() {
        TestBuild().use { build ->
            build.sample("sample.SampleContractsKt.lingering")

            val result = build.build("generateOpenApi")

            assertEquals(TaskOutcome.SUCCESS, result.task(":generateOpenApi")?.outcome)
        }
    }

    @Test
    fun `the task runs from a reused configuration cache`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.build("generateOpenApi", "--configuration-cache")
            build.delete("build/openapi/openapi.json")

            val result = build.build("generateOpenApi", "--configuration-cache")

            assertContains(result.output, "Reusing configuration cache.")
            assertEquals(TaskOutcome.SUCCESS, result.task(":generateOpenApi")?.outcome)
        }
    }

    @Test
    fun `the same project in another directory takes the document from the build cache`() {
        val cache = Files.createTempDirectory("http4k-openapi-cache").toFile()
        val settings =
            "rootProject.name = \"sample\"\n" +
                "buildCache { local { directory = file(\"${cache.invariantSeparatorsPath}\") } }\n"
        try {
            TestBuild().use { first ->
                TestBuild().use { second ->
                    listOf(first, second).forEach {
                        it.javaProvider("/items")
                        it.write("settings.gradle.kts", settings)
                    }
                    first.build("generateOpenApi", "--build-cache")

                    val result = second.build("generateOpenApi", "--build-cache")

                    assertEquals(TaskOutcome.FROM_CACHE, result.task(":generateOpenApi")?.outcome)
                }
            }
        } finally {
            cache.deleteRecursively()
        }
    }

    private companion object {
        const val ILLEGAL_STATE = "java.lang.IllegalStateException"
        const val ILLEGAL_ARGUMENT = "java.lang.IllegalArgumentException"
    }
}
