package io.github.mrlarkyy.http4k.openapi.samples.readme

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains

class SampleDependenciesTest {
    @Test
    fun `the samples run against the library of the working tree`() {
        val location = KotlinxApiRenderer::class.java.protectionDomain.codeSource.location

        // Tests run in the module directory, two levels below the repository root.
        val built = File("../../http4k/build").canonicalFile.invariantSeparatorsPath
        assertContains(File(location.toURI()).canonicalFile.invariantSeparatorsPath, "$built/")
    }
}
