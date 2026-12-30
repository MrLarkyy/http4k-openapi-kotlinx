plugins {
    id("h4oa.kotlin-jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// snippet:start install
dependencies {
    implementation("io.github.mrlarkyy:http4k-openapi-kotlinx:0.1.0-SNAPSHOT")
}
// snippet:end install

// The README drift test reads these files. Without them as inputs a changed README leaves the tests up to date.
tasks.test {
    inputs
        .file(rootProject.file("README.md"))
        .withPropertyName("readme")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .files(rootProject.fileTree("samples") { exclude("**/build/**") })
        .withPropertyName("samples")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// The sample declares the published coordinates; inside this build they resolve to the module that publishes them.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.mrlarkyy:http4k-openapi-kotlinx:${project.version}")).using(project(":http4k"))
    }
}
