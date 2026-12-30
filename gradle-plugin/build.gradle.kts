import org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    `java-gradle-plugin`
    id("h4oa.kotlin-jvm")
}

val gradleLowest =
    libs.versions.gradle.lowest
        .get()

kotlin {
    explicitApi()
    coreLibrariesVersion =
        libs.versions.kotlin.stdlib.lowest
            .get()

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(BinariesSource.MAIN_COMPILATION)
        referenceDumpDir.set(layout.projectDirectory.dir("api"))
    }
}

gradlePlugin {
    plugins {
        create("http4kOpenApi") {
            id = "io.github.mrlarkyy.http4k-openapi"
            implementationClass = "io.github.mrlarkyy.http4k.openapi.gradle.Http4kOpenApiPlugin"
            displayName = "http4k OpenAPI"
            description = "Generates the OpenAPI document of an http4k contract at build time."
        }
    }
}

// Declares the supported Gradle range: an older Gradle rejects the plugin when it resolves it.
for (variant in listOf("apiElements", "runtimeElements")) {
    configurations.named(variant) {
        attributes {
            attribute(GradlePluginApiVersion.GRADLE_PLUGIN_API_VERSION_ATTRIBUTE, objects.named(gradleLowest))
        }
    }
}

tasks.validatePlugins {
    enableStricterValidation.set(true)
}

tasks.test {
    systemProperty("h4oa.gradle.lowest", gradleLowest)
}

// Stable names for the Kotlin ABI validation tasks (checkKotlinAbi, updateKotlinAbi).
tasks.register("apiCheck") {
    group = "verification"
    description = "Verifies the public API against the committed dump (alias of checkKotlinAbi)."
    dependsOn("checkKotlinAbi")
}

tasks.register("apiDump") {
    group = "other"
    description = "Updates the committed public API dump (alias of updateKotlinAbi)."
    dependsOn("updateKotlinAbi")
}

tasks.named("check") {
    dependsOn("apiCheck")
}
