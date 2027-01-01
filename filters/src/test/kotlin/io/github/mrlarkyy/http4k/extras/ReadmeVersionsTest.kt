package io.github.mrlarkyy.http4k.extras

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadmeVersionsTest {
    @Test
    fun `the README filters table names the http4k of this matrix entry`() {
        val entry = System.getProperty("h4oa.matrix.entry")
        // Tests run in the module directory, one level below the repository root.
        val section =
            File("../README.md")
                .readLines()
                .dropWhile { it != "## Filters" }
                .drop(1)
                .takeWhile { !it.startsWith("## ") }

        val versions =
            section
                .map { line -> line.split('|').map { it.trim() } }
                .filter { it.getOrNull(1) == entry }
                .map { it.getOrNull(2) }

        assertEquals(listOf<String?>(System.getProperty("h4oa.http4k.version")), versions)
    }
}
