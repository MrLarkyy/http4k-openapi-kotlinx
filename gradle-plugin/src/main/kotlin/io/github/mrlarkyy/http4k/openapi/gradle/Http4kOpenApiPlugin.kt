package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.language.base.plugins.LifecycleBasePlugin
import java.io.File
import java.nio.file.Files

/**
 * The `io.github.mrlarkyy.http4k-openapi` plugin: adds the `http4kOpenApi` extension ([Http4kOpenApiExtension]), the
 * `generateOpenApi` task ([GenerateOpenApiTask]), the `updateOpenApiBaseline` task ([UpdateOpenApiBaselineTask]) and
 * the `checkOpenApi` task ([CheckOpenApiTask]), which `check` runs once the `base` plugin, or one that applies it such
 * as `java`, is there.
 */
public class Http4kOpenApiPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.pluginManager.apply("jvm-toolchains")
        val toolchains = target.extensions.getByType(JavaToolchainService::class.java)
        val extension = target.extensions.create("http4kOpenApi", Http4kOpenApiExtension::class.java)
        extension.documentPath.convention("/openapi.json")
        extension.outputFile.convention(target.layout.buildDirectory.file("openapi/openapi.json"))
        extension.baselineFile.convention(target.layout.projectDirectory.file("openapi/baseline.json"))
        extension.reportFile.convention(target.layout.buildDirectory.file("reports/openapi/changes.txt"))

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

        val update =
            target.tasks.register("updateOpenApiBaseline", UpdateOpenApiBaselineTask::class.java) { task ->
                task.group = "verification"
                task.description = "Replaces the OpenAPI baseline with the generated document."
                task.documentFile.set(generate.flatMap { it.outputFile })
                task.baselineFile.set(extension.baselineFile)
            }

        val check =
            target.tasks.register("checkOpenApi", CheckOpenApiTask::class.java) { task ->
                task.group = "verification"
                task.description = "Fails on breaking changes of the OpenAPI document against the baseline."
                task.baselineFile.set(extension.baselineFile)
                task.documentFile.set(generate.flatMap { it.outputFile })
                task.reportFile.set(extension.reportFile)
                task.mustRunAfter(update)
            }
        // Not in the task action: a build cache hit skips it and restores the document over the output file.
        generate.configure { task ->
            val approved = check.get().baselineFile
            val output = task.outputFile
            // The path of a baseline that another task writes may be known only once that task has run.
            task.dependsOn(target.files(approved))
            task.onlyIf {
                requireSeparate(approved.orNull?.asFile, output.get().asFile)
                true
            }
        }
        target.pluginManager.withPlugin("base") {
            target.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME) { it.dependsOn(check) }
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

    private companion object {
        /** Generating would overwrite the approved document. */
        private fun requireSeparate(
            baseline: File?,
            output: File,
        ) {
            if (baseline == null) return
            val same =
                baseline.absoluteFile.normalize() == output.absoluteFile.normalize() ||
                    (baseline.exists() && output.exists() && Files.isSameFile(baseline.toPath(), output.toPath()))
            if (same) {
                throw GradleException(
                    "The OpenAPI baseline and the generated document are the same file, $baseline, so generating would " +
                        "overwrite the approved document. Set http4kOpenApi.baselineFile or http4kOpenApi.outputFile " +
                        "to another file.",
                )
            }
        }
    }
}
