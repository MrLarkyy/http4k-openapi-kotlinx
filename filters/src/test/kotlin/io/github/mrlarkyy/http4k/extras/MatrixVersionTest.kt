package io.github.mrlarkyy.http4k.extras

import org.http4k.core.Request
import java.io.File
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals

class MatrixVersionTest {
    @Test
    fun `the http4k on the test classpath is the version the matrix entry claims`() {
        val source = Request::class.java.protectionDomain.codeSource
        val jar = File(source.location.toURI())

        val manifest = JarFile(jar).use { it.manifest }
        val actual = manifest.mainAttributes.getValue("http4k_version")

        assertEquals(System.getProperty("h4oa.http4k.version"), actual)
    }
}
