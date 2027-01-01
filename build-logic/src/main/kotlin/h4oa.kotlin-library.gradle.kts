import io.github.mrlarkyy.http4k.openapi.build.ForbiddenDependencyCheck
import io.github.mrlarkyy.http4k.openapi.build.LibraryPublishingExtension
import io.github.mrlarkyy.http4k.openapi.build.ReferenceService
import org.jetbrains.kotlin.gradle.dsl.abi.BinariesSource
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("h4oa.kotlin-jvm")
    id("h4oa.version-matrix")
    id("h4oa.publishing")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val library = extensions.create<LibraryPublishingExtension>("h4oaLibrary")

kotlin {
    explicitApi()
    coreLibrariesVersion = catalog.findVersion("kotlin-stdlib-lowest").get().requiredVersion

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        binariesSource.set(BinariesSource.MAIN_COMPILATION)
        referenceDumpDir.set(layout.projectDirectory.dir("api"))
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

val checkNoReferenceService =
    tasks.register<ForbiddenDependencyCheck>("checkNoReferenceService") {
        description = "Fails when a published module depends on a reference module."
        group = "verification"
        subject.set(project.name)
        forbiddenGroups.add(ReferenceService.GROUP)
        marker.set(layout.buildDirectory.file("h4oa/checkNoReferenceService.ok"))
        inspect(configurations.getByName("compileClasspath"))
        inspect(configurations.getByName("runtimeClasspath"))
    }

tasks.named("check") { dependsOn(checkNoReferenceService) }

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}

// The module script sets the extension after this plugin is applied, so the artifact id is read once it is evaluated.
afterEvaluate {
    publishing.publications.named<MavenPublication>("maven") {
        artifactId = library.artifactId.get()
        pom.name.set(library.artifactId)
    }
}
