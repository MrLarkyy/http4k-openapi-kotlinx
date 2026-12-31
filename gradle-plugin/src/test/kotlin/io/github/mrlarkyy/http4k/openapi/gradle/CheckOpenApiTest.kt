package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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
    fun `the check runs from a reused configuration cache and is up to date for the same documents`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{}}""")
            build.build("checkOpenApi", "--configuration-cache")

            val same = build.build("checkOpenApi", "--configuration-cache")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{"/items":{}}}""")
            val changed = build.build("checkOpenApi", "--configuration-cache")

            assertEquals(TaskOutcome.UP_TO_DATE, same.task(":checkOpenApi")?.outcome)
            assertContains(changed.output, "Reusing configuration cache.")
            assertContains(changed.output, "COMPATIBLE /paths/~1items/post: operation added")
        }
    }

    @Test
    fun `a control character in a document key is not logged`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{"/gone\u001b[2J":{}}}""")

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "BREAKING /paths/~1gone[2J: path removed")
            assertContains(build.text(REPORT), "\n/paths/~1gone\\u001b[2J: path removed\n")
        }
    }

    @Test
    fun `the report lists every difference of two documents with its class`() {
        TestBuild().use { build ->
            build.compare(
                """{"openapi":"3.1.0","info":{"title":"t","version":"1"},""" +
                    """"paths":{"/items":{"get":{"description":"old"},"post":{}}},""" +
                    """"components":{"schemas":{"Unused":{"type":"string"}}}}""",
                """{"openapi":"3.1.0","info":{"title":"t","version":"1"},""" +
                    """"paths":{"/items":{"get":{"description":"new",""" +
                    """"parameters":[{"name":"q","in":"query","required":true,"schema":{}}]}},"/new":{}},""" +
                    """"components":{"schemas":{"Unused":{"type":"integer"}}}}""",
            )

            build.buildAndFail("compare")

            assertEquals(
                """
                Breaking (3)
                /paths/~1items/get/parameters/0: required parameter 'q' in query added
                /paths/~1items/post: operation removed
                /paths/~1items/get/parameters: part of the change at /paths/~1items/get/parameters/0

                Not compared (1)
                /components/schemas/Unused/type: differs, not compared at this place; an effect on a client is listed at the operation that uses it

                Compatible (2)
                /paths/~1new: path added
                /paths/~1items/get/description: differs, without a meaning for a client

                """.trimIndent(),
                build.text("changes.txt"),
            )
        }
    }

    @Test
    fun `a difference behind a breaking change or a changed server default is not listed as compatible`() {
        fun document(
            description: String,
            server: String,
            item: String,
        ) = """{"openapi":"3.1.0","servers":[{"url":"/{h}","variables":{"h":{"default":"$server"}}}],""" +
            """"paths":{"/items":{"get":{"parameters":[{"name":"q","in":"query","description":"$description",""" +
            """"schema":{}}]},"post":{"requestBody":{"content":{"application/json":""" +
            """{"schema":{"${'$'}ref":"#/components/schemas/Item"}}}}}}},""" +
            """"components":{"schemas":{"Item":{"type":"object",$item}}}}"""

        TestBuild().use { build ->
            build.compare(
                document("old", "a", """"properties":{"100%":{"type":"string"},"k":{"const":"a"},"y":{}}"""),
                document(
                    "new",
                    "b",
                    """"required":["y"],"properties":{"100%":{"type":"integer"},"k":{"const":"b"},"y":{}}""",
                ),
            )

            build.buildAndFail("compare")

            assertEquals(
                """
                Breaking (3)
                #/components/schemas/Item/properties/100%/type: the type changed from [string] to [integer]
                #/components/schemas/Item/properties/k/enum: the enum value "a" was removed
                #/components/schemas/Item/properties/y: the property became required

                Not compared (4)
                /servers/0/variables: changed, not compared
                /components/schemas/Item/properties/k/const: differs, not compared at this place; an effect on a client is listed at the operation that uses it
                /components/schemas/Item/required: differs, not compared at this place; an effect on a client is listed at the operation that uses it
                /servers/0/variables/h/default: part of the change at /servers/0/variables

                Compatible (2)
                #/components/schemas/Item/properties/k/enum: the enum value "b" was added
                /paths/~1items/get/parameters/0/description: differs, without a meaning for a client

                """.trimIndent(),
                build.text("changes.txt"),
            )
        }
    }

    @Test
    fun `with a reference that is not followed an unclassified difference is listed as not compared`() {
        fun document(
            version: String,
            type: String,
        ) = """{"openapi":"3.1.0","info":{"title":"t","version":"$version"},"paths":{},""" +
            """"components":{"schemas":{"A":{"${'$'}ref":"x.json"},"B":{"type":"$type"}}}}"""

        TestBuild().use { build ->
            build.compare(document("1", "string"), document("2", "integer"))

            build.buildAndFail("compare")

            assertEquals(
                """
                Breaking (1)
                /components/schemas/A/${'$'}ref: the documents differ and hold a reference that is not followed, to 'x.json', so the change cannot be classified

                Not compared (1)
                /components/schemas/B/type: differs, not compared, as the reference to 'x.json' is not followed

                Compatible (1)
                /info/version: differs, without a meaning for a client

                """.trimIndent(),
                build.text("changes.txt"),
            )
        }
    }

    @Test
    fun `equal documents pass with an empty report even when the comparison would reject them`() {
        TestBuild().use { build ->
            val dangling = """{"openapi":"3.1.0","paths":{"/a":{"${'$'}ref":"#/components/pathItems/Nope"}}}"""
            build.compare(dangling, dangling)

            build.build("compare")

            assertEquals("No differences\n", build.text("changes.txt"))
        }
    }

    @Test
    fun `the report is at the configured place after a failing check and is removed when nothing is compared`() {
        TestBuild().use { build ->
            build.javaProvider("/items", """http4kOpenApi { reportFile.set(file("custom/changes.txt")) }""")
            build.write(BASELINE, """{"openapi":"3.1.0","paths":{"/gone":{}}}""")

            val failed = build.buildAndFail("checkOpenApi")

            assertContains(failed.output, "custom")
            assertContains(build.text("custom/changes.txt"), "/paths/~1gone: path removed")

            build.delete(BASELINE)
            build.buildAndFail("checkOpenApi")

            assertFalse(build.exists("custom/changes.txt"))
        }
    }

    @Test
    fun `a report file that is the baseline fails and leaves the baseline alone`() {
        TestBuild().use { build ->
            val baseline = """{"openapi":"3.1.0","paths":{}}"""
            build.javaProvider("/items", """http4kOpenApi { reportFile.set(file("$BASELINE")) }""")
            build.write(BASELINE, baseline)

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "would replace a compared document")
            assertEquals(baseline, build.text(BASELINE))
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

    @Test
    fun `a report of many changes is cut and says how many are left out`() {
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(BASELINE, (0..1000).joinToString(",", """{"openapi":"3.1.0","paths":{""", "}}") { """"/$it":{}""" })

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "1001 breaking change(s)")
            assertContains(result.output, "and 1 more not listed here")
            assertContains(result.output, "COMPATIBLE /paths/~1items: path added")
            val breaking = build.text(REPORT).substringAfter("Breaking (1001)\n").substringBefore("\n\n")
            assertEquals(1001, breaking.lines().size)
        }
    }

    // Each of the 80 levels holds a reference to the next one, so the branches in the last are copied into all of them.
    @Test
    fun `a small baseline that needs any amount of memory fails instead of taking down the daemon`() {
        val levels =
            (1..80).joinToString("") { level ->
                """{"minLength":1,"${'$'}ref":"#/components/schemas/A${"/items".repeat(level)}","items":"""
            }
        val branches = List(100_000) { """{"minLength":1}""" }.joinToString(",")
        TestBuild().use { build ->
            build.javaProvider("/items")
            build.write(
                BASELINE,
                """{"openapi":"3.1.0","paths":{"/items":{"post":{"responses":{"200":{"content":{"application/json":""" +
                    """{"schema":{"${'$'}ref":"#/components/schemas/A"}}}}}}}},""" +
                    """"components":{"schemas":{"A":$levels{"allOf":[$branches]}${"}".repeat(80)}}}}""",
            )

            val result = build.buildAndFail("checkOpenApi")

            assertContains(result.output, "baseline.json was stopped: it needs more than the limit of 2048 MiB of memory")
        }
    }

    @TestFactory
    fun `an unusable baseline fails with the file and the reason`(): List<DynamicTest> {
        val dangling =
            """{"openapi":"3.1.0","paths":{"/items":{"post":{"responses":{"200":{"content":{"application/json":""" +
                """{"schema":{"${'$'}ref":"#/components/schemas/Nope"}}}}}}}}}"""
        return listOf(
            Triple("missing", null, "Run updateOpenApiBaseline"),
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

    /** A task `compare` of the two documents, which writes its report to `changes.txt`. */
    private fun TestBuild.compare(
        baseline: String,
        document: String,
    ) {
        write(
            "build.gradle.kts",
            """
            plugins { id("io.github.mrlarkyy.http4k-openapi") }
            tasks.register<io.github.mrlarkyy.http4k.openapi.gradle.CheckOpenApiTask>("compare") {
                baselineFile.set(file("old.json"))
                documentFile.set(file("new.json"))
                reportFile.set(file("changes.txt"))
            }
            """.trimIndent(),
        )
        write("old.json", baseline)
        write("new.json", document)
    }

    private companion object {
        const val BASELINE = "openapi/baseline.json"
        const val REPORT = "build/reports/openapi/changes.txt"
    }
}
