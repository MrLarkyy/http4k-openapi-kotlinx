package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.toolchain.JavaToolchainService

/**
 * The `io.github.mrlarkyy.http4k-openapi` plugin: adds the `http4kOpenApi` extension ([Http4kOpenApiExtension]) and
 * the `generateOpenApi` task ([GenerateOpenApiTask]).
 */
public class Http4kOpenApiPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply("jvm-toolchains")
        val toolchains = target.extensions.getByType(JavaToolchainService::class.java)
        val extension = target.extensions.create("http4kOpenApi", Http4kOpenApiExtension::class.java)
        extension.documentPath.convention("/openapi.json")
        extension.outputFile.convention(target.layout.buildDirectory.file("openapi/openapi.json"))
        extension.baselineFile.convention(target.layout.projectDirectory.file("openapi/baseline.json"))

        val generate =
            target.tasks.register("generateOpenApi", GenerateOpenApiTask::class.java) { task ->
                task.group = "documentation"
                task.description = "Generates the OpenAPI document of an http4k contract."
                task.contractProvider.set(extension.contractProvider)
                task.documentPath.set(extension.documentPath)
                task.runtimeClasspath.from(extension.runtimeClasspath)
                task.outputFile.set(extension.outputFile)
                task.javaLauncher.convention(toolchains.launcherFor { })
            }

        target.pluginManager.withPlugin("java") {
            val sourceSets = target.extensions.getByType(SourceSetContainer::class.java)
            extension.runtimeClasspath.from(
                sourceSets.named(SourceSet.MAIN_SOURCE_SET_NAME).map { it.runtimeClasspath },
            )
            val java = target.extensions.getByType(JavaPluginExtension::class.java)
            generate.configure { it.javaLauncher.convention(toolchains.launcherFor(java.toolchain)) }
        }
    }
}
