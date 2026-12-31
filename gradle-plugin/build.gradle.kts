import org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    `java-gradle-plugin`
    id("h4oa.kotlin-jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val gradleLowest =
    libs.versions.gradle.lowest
        .get()

// Code of the forked JVM, packed into the plugin as a jar so that it never shares a classpath with Gradle.
val runner: SourceSet = sourceSets.create("runner")

// Contracts the functional tests generate documents from.
val sample: SourceSet = sourceSets.create("sample")

dependencies {
    implementation(libs.kotlinx.serialization.json)
    add(runner.compileOnlyConfigurationName, libs.http4k.core)
    add(sample.implementationConfigurationName, project(":http4k"))
}

val runnerJar =
    tasks.register<Jar>("runnerJar") {
        archiveFileName.set("runner.jar")
        destinationDirectory.set(layout.buildDirectory.dir("runner"))
        from(runner.output)
    }

// The comparison for the JVM that checkOpenApi starts. The libraries are packed in, because Gradle rewrites those on the
// classpath of a plugin to call classes of its own.
val checkerJar =
    tasks.register<Jar>("checkerJar") {
        archiveFileName.set("checker.jar")
        destinationDirectory.set(layout.buildDirectory.dir("checker"))
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        from(sourceSets.main.map { it.output.classesDirs }) {
            include("io/github/mrlarkyy/http4k/openapi/gradle/compare/**")
            include("io/github/mrlarkyy/http4k/openapi/gradle/internal/**")
        }
        from({ configurations.runtimeClasspath.get().map { zipTree(it) } }) {
            exclude("META-INF/versions/**", "**/module-info.class")
        }
    }

tasks.processResources {
    from(checkerJar) {
        into("io/github/mrlarkyy/http4k/openapi/gradle/compare")
    }
    from(runnerJar) {
        into("io/github/mrlarkyy/http4k/openapi/gradle")
    }
}

val sampleRuntime: Configuration = configurations.getByName(sample.runtimeClasspathConfigurationName)

// The declared versions are the lowest supported ones; this resolves the same sample against the newest.
val sampleNewestRuntime: Configuration =
    configurations.create("sampleNewestRuntimeClasspath") {
        isCanBeConsumed = false
        isCanBeResolved = true
        extendsFrom(sampleRuntime)
        attributes {
            for (key in sampleRuntime.attributes.keySet()) {
                @Suppress("UNCHECKED_CAST")
                attribute(key as Attribute<Any>, requireNotNull(sampleRuntime.attributes.getAttribute(key)))
            }
        }
        val http4k =
            libs.versions.http4k.newest
                .get()
        val serialization =
            libs.versions.kotlinx.serialization.newest
                .get()
        resolutionStrategy.eachDependency {
            when {
                requested.group == "org.http4k" -> {
                    useVersion(http4k)
                }

                requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-serialization-") -> {
                    useVersion(serialization)
                }
            }
        }
    }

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
    systemProperty(
        "h4oa.kotlin",
        libs.versions.kotlin
            .asProvider()
            .get(),
    )
    for ((entry, dependencies) in listOf("lowest" to sampleRuntime, "newest" to sampleNewestRuntime)) {
        val classpath = sample.output + dependencies
        inputs
            .files(classpath)
            .withNormalizer(ClasspathNormalizer::class.java)
            .withPropertyName("sample-$entry")
        jvmArgumentProviders.add(
            CommandLineArgumentProvider { listOf("-Dh4oa.sample.$entry=" + classpath.asPath) },
        )
    }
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
