package io.github.mrlarkyy.http4k.openapi.build

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class LibraryPublishingConventionTest {
    private lateinit var root: File

    @BeforeTest
    fun createProject() {
        root = Files.createTempDirectory("library-publishing").toFile()
        val catalog = File("../gradle/libs.versions.toml").canonicalFile.invariantSeparatorsPath
        File(root, "settings.gradle").writeText(
            """
            rootProject.name = 'probe'
            dependencyResolutionManagement {
                repositories { mavenCentral() }
                versionCatalogs { create('libs') { from(files('$catalog')) } }
            }
            """.trimIndent(),
        )
        File(root, "build.gradle").writeText(
            """
            plugins { id 'h4oa.kotlin-library' }
            group = 'probe.group'
            version = '1.0.0'
            h4oaLibrary { artifactId = 'probe' }
            """.trimIndent(),
        )
        File(root, "README.md").writeText("# Probe\n")
        val sources = File(root, "src/main/kotlin").apply { mkdirs() }
        File(sources, "Probe.kt").writeText("public fun probe(): Int = 1\n")
    }

    @AfterTest
    fun deleteProject() {
        root.deleteRecursively()
    }

    @Test
    fun `publishing a library writes the files and POM metadata Maven Central requires`() {
        publisher().build()

        val published = File(root, "build/release-repository/probe/group/probe/1.0.0")
        assertContains(entries(File(published, "probe-1.0.0.jar")), "ProbeKt.class")
        assertContains(entries(File(published, "probe-1.0.0-sources.jar")), "Probe.kt")
        assertContains(entries(File(published, "probe-1.0.0-javadoc.jar")), "README.md")
        val pom = File(published, "probe-1.0.0.pom")
        assertEquals("probe", text(pom, "/project/name"))
        assertEquals(
            "OpenAPI documents for http4k contracts, generated from kotlinx.serialization descriptors.",
            text(pom, "/project/description"),
        )
        assertEquals("https://github.com/MrLarkyy/http4k-openapi-kotlinx", text(pom, "/project/url"))
        assertEquals("The Apache License, Version 2.0", text(pom, "/project/licenses/license/name"))
        assertEquals("https://www.apache.org/licenses/LICENSE-2.0.txt", text(pom, "/project/licenses/license/url"))
        assertEquals("MrLarkyy", text(pom, "/project/developers/developer/name"))
        assertEquals("https://github.com/MrLarkyy", text(pom, "/project/developers/developer/url"))
        assertEquals("https://github.com/MrLarkyy/http4k-openapi-kotlinx", text(pom, "/project/scm/url"))
        assertEquals(
            "scm:git:https://github.com/MrLarkyy/http4k-openapi-kotlinx.git",
            text(pom, "/project/scm/connection"),
        )
        assertEquals(
            "scm:git:ssh://git@github.com/MrLarkyy/http4k-openapi-kotlinx.git",
            text(pom, "/project/scm/developerConnection"),
        )
    }

    @Test
    fun `publishing with an unusable key in the environment fails`() {
        val failure = publisher(environment = signing("not a key")).buildAndFail()

        assertContains(failure.output, "signMavenPublication")
        assertContains(failure.output, "Could not read PGP secret key")
    }

    @Test
    fun `publishing with an empty key in the environment fails`() {
        val failure = publisher(environment = signing("")).buildAndFail()

        assertContains(failure.output, "signMavenPublication")
        assertContains(failure.output, "Could not read PGP secret key")
    }

    @Test
    fun `a project that applies only the publishing convention publishes a complete publication`() {
        applyPublishingOnly()

        publisher().build()

        val published = File(root, "build/release-repository/probe/group/probe/1.0.0")
        assertContains(entries(File(published, "probe-1.0.0-sources.jar")), "Probe.kt")
        assertContains(entries(File(published, "probe-1.0.0-javadoc.jar")), "README.md")
        assertEquals(
            "https://github.com/MrLarkyy/http4k-openapi-kotlinx",
            text(File(published, "probe-1.0.0.pom"), "/project/url"),
        )
    }

    @Test
    fun `a project that applies only the publishing convention signs the publication it declares`() {
        applyPublishingOnly()

        val failure = publisher(environment = signing("not a key")).buildAndFail()

        assertContains(failure.output, "signMavenPublication")
        assertContains(failure.output, "Could not read PGP secret key")
    }

    @Test
    fun `a signing key given as a Gradle property is ignored`() {
        publisher("-PsigningInMemoryKey=not a key").build()

        val published = File(root, "build/release-repository/probe/group/probe/1.0.0").list().orEmpty()
        assertContains(published.toList(), "probe-1.0.0.pom")
        assertEquals(emptyList(), published.filter { it.endsWith(".asc") })
    }

    private fun applyPublishingOnly() {
        File(root, "build.gradle").writeText(
            """
            plugins { id 'h4oa.publishing' }
            group = 'probe.group'
            version = '1.0.0'
            publishing.publications.create('maven', MavenPublication) { from components.java }
            """.trimIndent(),
        )
    }

    private fun signing(key: String) = mapOf("SIGNING_KEY" to key, "SIGNING_PASSWORD" to "secret")

    private fun publisher(
        vararg arguments: String,
        environment: Map<String, String> = emptyMap(),
    ) = GradleRunner
        .create()
        .withProjectDir(root)
        .withPluginClasspath()
        // A release shell may hold the real key; the probe must not see it.
        .withEnvironment(System.getenv().filterKeys { !it.startsWith("SIGNING_") } + environment)
        .withArguments(
            "publishAllPublicationsToReleaseRepository",
            "--configuration-cache",
            "--stacktrace",
            *arguments,
        )

    private fun entries(jar: File): List<String> = ZipFile(jar).use { zip -> zip.entries().toList().map { it.name } }

    private fun text(
        pom: File,
        path: String,
    ): String =
        XPathFactory
            .newInstance()
            .newXPath()
            .evaluate(path, DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom))
}
