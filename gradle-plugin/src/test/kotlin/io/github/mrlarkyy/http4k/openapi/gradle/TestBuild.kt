package io.github.mrlarkyy.http4k.openapi.gradle

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files

/**
 * A temporary build that applies the plugin under test; [gradleVersion] null means the Gradle running the tests. The
 * name of its directory starts with [directoryName]. With [pluginFromClasspath] false, the build has to resolve the
 * plugin from a repository, as a user's build does.
 */
internal class TestBuild(
    private val gradleVersion: String? = null,
    directoryName: String = "http4k-openapi",
    private val pluginFromClasspath: Boolean = true,
) : AutoCloseable {
    private val directory: File = Files.createTempDirectory(directoryName).toFile()

    init {
        write("settings.gradle.kts", "rootProject.name = \"sample\"\n")
    }

    fun write(
        path: String,
        content: String,
    ) {
        val file = directory.resolve(path)
        file.parentFile.mkdirs()
        file.writeText(content)
    }

    /** Copies the files of [source] into the build. */
    fun copy(source: File) {
        source.copyRecursively(directory, overwrite = true)
    }

    fun path(path: String): String = directory.resolve(path).absolutePath

    /** A build that runs [provider] of the `sample` source set on the [http4k] entry of the supported range. */
    fun sample(
        provider: String,
        http4k: String = "lowest",
        configuration: String = "",
    ) = write(
        "build.gradle.kts",
        """
        plugins { id("io.github.mrlarkyy.http4k-openapi") }
        http4kOpenApi {
            contractProvider.set("$provider")
            runtimeClasspath.from(${sampleClasspath(http4k)})
            $configuration
        }
        """.trimIndent(),
    )

    /** A Java build whose own class `Api` is the provider; its contract has one route at [route]. */
    fun javaProvider(
        route: String,
        script: String = "",
    ) {
        write(
            "build.gradle.kts",
            """
            plugins {
                java
                id("io.github.mrlarkyy.http4k-openapi")
            }
            dependencies { implementation(files(${sampleClasspath("lowest")})) }
            http4kOpenApi { contractProvider.set("Api.api") }
            $script
            """.trimIndent(),
        )
        write(
            "src/main/java/Api.java",
            """
            public class Api {
                public static kotlin.jvm.functions.Function1<org.http4k.core.Request, org.http4k.core.Response> api() {
                    return sample.SampleContractsKt.contractAt("$route");
                }
            }
            """.trimIndent(),
        )
    }

    fun sampleClasspath(http4k: String): String =
        requireNotNull(System.getProperty("h4oa.sample.$http4k")) { "h4oa.sample.$http4k is not set" }
            .split(File.pathSeparator)
            .joinToString { "\"${File(it).invariantSeparatorsPath}\"" }

    fun build(vararg arguments: String): BuildResult = runner(arguments).build()

    fun buildAndFail(vararg arguments: String): BuildResult = runner(arguments).buildAndFail()

    /** The member names of the object at [path] of the generated document. */
    fun keys(
        vararg path: String,
        document: String = DOCUMENT,
    ): Set<String> = path.fold(read(document)) { node, name -> node.getValue(name).jsonObject }.keys

    fun title(): String =
        read(DOCUMENT)
            .getValue("info")
            .jsonObject
            .getValue("title")
            .jsonPrimitive
            .content

    fun delete(path: String) = Files.delete(directory.resolve(path).toPath())

    /** Makes [path] a hard link to [target]. */
    fun link(
        path: String,
        target: String,
    ) {
        Files.createLink(directory.resolve(path).toPath(), directory.resolve(target).toPath())
    }

    fun exists(path: String): Boolean = directory.resolve(path).exists()

    fun text(path: String): String = directory.resolve(path).readText()

    private fun read(document: String): JsonObject = Json.parseToJsonElement(directory.resolve(document).readText()).jsonObject

    private fun runner(arguments: Array<out String>): GradleRunner {
        val runner =
            GradleRunner
                .create()
                .withProjectDir(directory)
                .withArguments(*arguments, "--stacktrace")
        if (pluginFromClasspath) runner.withPluginClasspath()
        gradleVersion?.let { runner.withGradleVersion(it) }
        return runner
    }

    // A daemon that still holds a file on Windows leaves it behind, which must not fail a test.
    override fun close() {
        directory.deleteRecursively()
    }

    private companion object {
        const val DOCUMENT = "build/openapi/openapi.json"
    }
}
