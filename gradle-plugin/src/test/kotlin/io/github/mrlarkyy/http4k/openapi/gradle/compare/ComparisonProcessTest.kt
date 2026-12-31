package io.github.mrlarkyy.http4k.openapi.gradle.compare

import org.gradle.api.GradleException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.util.stream.Collectors
import java.util.zip.ZipInputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class ComparisonProcessTest {
    @TempDir
    private lateinit var directory: File

    private fun document(
        name: String,
        paths: String,
    ): File = directory.resolve(name).apply { writeText("""{"openapi":"3.1.0","paths":{$paths}}""") }

    private fun work(): File = directory.resolve("work").apply { mkdir() }

    private fun children(): Set<Long> =
        ProcessHandle
            .current()
            .children()
            .map { it.pid() }
            .collect(Collectors.toSet())

    @Test
    fun `a comparison over the time limit is stopped and fails naming the baseline and the limit`() {
        val baseline = document("approved.json", "")
        val before = children()

        val failure =
            assertFailsWith<GradleException> {
                // No JVM starts within a millisecond.
                ComparisonProcess(work(), timeLimit = Duration.ofMillis(1)).compare(baseline, document("new.json", ""))
            }

        assertContains(failure.message.orEmpty(), baseline.path)
        assertContains(failure.message.orEmpty(), "limit of 1 ms")
        assertEquals(emptySet(), children() - before)
    }

    @Test
    fun `the comparison stops itself at the time limit when nobody else does`() {
        // Takes far longer than a millisecond to read.
        val baseline = document("approved.json", (0..200_000).joinToString(",") { """"/$it":{}""" })
        val work = work()
        work.resolve("documents.txt").writeText("$baseline\u0000$baseline")
        val java = File(System.getProperty("java.home"), "bin/java").path

        val process =
            ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ComparisonMain::class.java.name, "1")
                .directory(work)
                .redirectErrorStream(true)
                .redirectOutput(directory.resolve("output.txt"))
                .start()

        assertEquals(4, process.waitFor(), directory.resolve("output.txt").readText())
    }

    @Test
    fun `the jar with the bundled libraries holds their licence and names`() {
        val texts = HashMap<String, String>()

        ZipInputStream(assertNotNull(ComparisonProcess::class.java.getResourceAsStream("checker.jar"))).use { jar ->
            generateSequence(jar::getNextEntry)
                .filter { it.name in setOf("META-INF/LICENSE", "META-INF/THIRD-PARTY.txt") }
                .forEach { texts[it.name] = jar.readBytes().decodeToString() }
        }

        assertContains(texts["META-INF/LICENSE"].orEmpty(), "Apache License")
        val libraries = texts["META-INF/THIRD-PARTY.txt"].orEmpty()
        assertContains(libraries, "org.jetbrains.kotlin:kotlin-stdlib:")
        assertContains(libraries, "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:")
        assertContains(libraries, "org.jetbrains:annotations:")
    }

    @Test
    fun `a comparison over the memory limit fails naming the baseline and the limit`() {
        val baseline = document("approved.json", (0..200_000).joinToString(",") { """"/$it":{}""" })

        val failure =
            assertFailsWith<GradleException> {
                ComparisonProcess(work(), maxHeapMegabytes = 16).compare(baseline, document("new.json", ""))
            }

        assertContains(failure.message.orEmpty(), baseline.path)
        assertContains(failure.message.orEmpty(), "limit of 16 MiB of memory")
    }

    @Test
    fun `the failure of an earlier comparison is not taken for that of a good one`() {
        val process = ComparisonProcess(work())
        val good = document("good.json", """"/a":{}""")
        val broken = document("broken.json", """"/a":[]""")

        val failure = assertFailsWith<GradleException> { process.compare(broken, good) }
        val report = process.compare(good, good)

        assertContains(failure.message.orEmpty(), "'/paths/~1a' in the baseline document is not an object")
        assertContains(failure.message.orEmpty(), broken.path)
        assertEquals(0, report.total)
    }

    @Test
    fun `a change of a schema that a request and a response use is in both reports once, as breaking`() {
        fun exchanging(
            name: String,
            schema: String,
        ): File {
            val content = """"content":{"application/json":{"schema":{"${'$'}ref":"#/components/schemas/I"}}}"""
            val paths = """{"/a":{"post":{"requestBody":{$content},"responses":{"200":{$content}}}}}"""
            val text = """{"openapi":"3.1.0","paths":$paths,"components":{"schemas":{"I":$schema}}}"""
            return directory.resolve(name).apply { writeText(text) }
        }
        val work = work()
        val baseline = exchanging("approved.json", """{"properties":{"a":{}}}""")
        val changed = "#/components/schemas/I/properties/b: a required property was added"

        val report =
            ComparisonProcess(work).compare(baseline, exchanging("new.json", """{"properties":{"a":{},"b":{}},"required":["b"]}"""))

        assertEquals(listOf("BREAKING $changed"), report.lines)
        assertEquals(listOf("Breaking (1)", changed, ""), work.resolve(ComparisonMain.CHANGES).readLines().take(3))
    }

    @Test
    fun `endless names and control characters of a document are cut from the report`() {
        val baseline = document("approved.json", """"/\n${"a".repeat(100_000)}":{}""")

        val report = ComparisonProcess(work()).compare(baseline, document("new.json", ""))

        assertEquals(1, report.totalBreaking)
        assertEquals(listOf("BREAKING /paths/~1".padEnd(999, 'a')), report.lines)
    }
}
