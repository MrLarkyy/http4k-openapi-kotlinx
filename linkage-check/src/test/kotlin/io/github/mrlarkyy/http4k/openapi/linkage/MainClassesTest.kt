package io.github.mrlarkyy.http4k.openapi.linkage

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MainClassesTest {
    private val directory: File = Files.createTempDirectory("main-classes").toFile()

    @AfterTest
    fun deleteDirectory() {
        directory.deleteRecursively()
    }

    @Test
    fun `sources without class files fail`() {
        val properties = mapOf("h4oa.linkage.classes" to directory.path, "h4oa.linkage.sources" to "2")

        val failure = assertFailsWith<IllegalStateException> { MainClasses.read(properties::get) }

        assertContains(failure.message.orEmpty(), "2 source files but no class file")
    }

    @Test
    fun `a missing property fails and names it`() {
        val withoutSources = mapOf("h4oa.linkage.classes" to directory.path)

        val failure = assertFailsWith<IllegalStateException> { MainClasses.read(withoutSources::get) }

        assertContains(failure.message.orEmpty(), "h4oa.linkage.sources is not set")
    }

    @Test
    fun `no sources and no classes give an empty list`() {
        val properties = mapOf("h4oa.linkage.classes" to directory.path, "h4oa.linkage.sources" to "0")

        val classes = MainClasses.read(properties::get)

        assertEquals(0, classes.size)
    }
}
