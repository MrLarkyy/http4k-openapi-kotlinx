package io.github.mrlarkyy.http4k.openapi.gradle.compare

import org.gradle.api.GradleException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.util.stream.Collectors
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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
    fun `endless names and control characters of a document are cut from the report`() {
        val baseline = document("approved.json", """"/\n${"a".repeat(100_000)}":{}""")

        val report = ComparisonProcess(work()).compare(baseline, document("new.json", ""))

        assertEquals(1, report.totalBreaking)
        assertEquals(listOf("BREAKING /paths/~1".padEnd(999, 'a')), report.lines)
    }
}
