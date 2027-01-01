import org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    `java-gradle-plugin`
    id("h4oa.publishing")
    id("org.jetbrains.kotlin.plugin.serialization")
    alias(libs.plugins.plugin.publish)
}

val publishedName = "http4k-openapi-gradle-plugin"
val pluginName = "http4k OpenAPI"
val pluginDescription = "Generates the OpenAPI document of an http4k contract at build time."

base {
    archivesName.set(publishedName)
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

// Names the libraries in checker.jar, and fails for one whose licence nobody looked up.
val bundledLibraries =
    tasks.register("bundledLibraries") {
        val libraries =
            configurations.runtimeClasspath
                .flatMap { it.incoming.artifacts.resolvedArtifacts }
                .map { artifacts -> artifacts.map { it.id.componentIdentifier.displayName }.sorted() }
        val apacheLicensed = listOf("org.jetbrains:annotations:", "org.jetbrains.kotlin:", "org.jetbrains.kotlinx:")
        val list = layout.buildDirectory.file("bundledLibraries/THIRD-PARTY.txt")
        inputs.property("libraries", libraries)
        inputs.property("apacheLicensed", apacheLicensed)
        outputs.file(list)
        doLast {
            val names = libraries.get()
            val unknown = names.filterNot { name -> apacheLicensed.any(name::startsWith) }
            check(unknown.isEmpty()) { "The licence of $unknown, packed into checker.jar, is not known to be Apache-2.0" }
            list.get().asFile.writeText(
                "This jar contains these libraries, under the Apache License, Version 2.0 (see LICENSE):\n\n" +
                    names.joinToString("") { "$it\n" },
            )
        }
    }

// The comparison for the JVM that checkOpenApi starts. The libraries are packed in, because Gradle rewrites those on the
// classpath of a plugin to call classes of its own.
val checkerJar =
    tasks.register<Jar>("checkerJar") {
        archiveFileName.set("checker.jar")
        destinationDirectory.set(layout.buildDirectory.dir("checker"))
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        metaInf {
            from(rootDir.resolve("LICENSE"), bundledLibraries)
        }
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
    website.set("https://github.com/MrLarkyy/http4k-openapi-kotlinx")
    vcsUrl.set("https://github.com/MrLarkyy/http4k-openapi-kotlinx.git")
    plugins {
        create("http4kOpenApi") {
            id = "io.github.mrlarkyy.http4k-openapi"
            implementationClass = "io.github.mrlarkyy.http4k.openapi.gradle.Http4kOpenApiPlugin"
            displayName = pluginName
            description = pluginDescription
            tags.set(listOf("http4k", "openapi", "kotlinx-serialization"))
        }
    }
}

publishing {
    repositories {
        // A local target, to look at what a release would publish.
        maven {
            name = "functionalTest"
            url = uri(layout.buildDirectory.dir("functional-test-repository"))
        }
    }
    // The publication of the plugin jar may be created after this script has run.
    publications.withType<MavenPublication>().matching { it.name == "pluginMaven" }.configureEach {
        artifactId = publishedName
        pom.name.set(pluginName)
        pom.description.set(pluginDescription)
    }
}

// The portal plugin also reads Gradle properties, but a variable of the environment wins over them: with both variables
// required, the credentials come from the environment only.
tasks.named("publishPlugins") {
    val credentials =
        listOf("GRADLE_PUBLISH_KEY", "GRADLE_PUBLISH_SECRET").associateWith { providers.environmentVariable(it) }
    doFirst {
        val missing = credentials.filterValues { it.orNull.isNullOrBlank() }.keys
        check(missing.isEmpty()) { "publishPlugins needs these environment variables: ${missing.joinToString()}" }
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

// The documents that http4k renders, as approved in the tests module.
tasks.processTestResources {
    from(rootDir.resolve("tests/src/test/resources/golden")) {
        into("golden")
    }
}

tasks.test {
    // PublishedPluginTest runs the example build against the plugin as it is published. The jar and the POMs are the
    // inputs, not the repository: the names of its snapshot files carry the time of publishing.
    dependsOn("publishAllPublicationsToFunctionalTestRepository")
    inputs
        .files(tasks.named("jar"))
        .withNormalizer(ClasspathNormalizer::class.java)
        .withPropertyName("publishedJar")
    inputs
        .files(tasks.withType<GenerateMavenPom>())
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("publishedPoms")
    val example = rootDir.resolve("samples/gradle-plugin")
    inputs
        .files(fileTree(example) { exclude("build/**", ".gradle/**", ".kotlin/**") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("example")
    val repository = layout.buildDirectory.dir("functional-test-repository")
    val publications = layout.buildDirectory.dir("publications")
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dh4oa.example=$example",
                "-Dh4oa.repository=" + repository.get().asFile,
                "-Dh4oa.publications=" + publications.get().asFile,
            )
        },
    )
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
