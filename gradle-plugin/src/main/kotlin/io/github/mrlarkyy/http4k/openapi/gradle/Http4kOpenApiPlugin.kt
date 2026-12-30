package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project

/** The `io.github.mrlarkyy.http4k-openapi` plugin: registers the `generateOpenApi` task. */
public class Http4kOpenApiPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.tasks.register("generateOpenApi") { task ->
            task.group = "documentation"
            task.description = "Generates the OpenAPI document of an http4k contract."
        }
    }
}
