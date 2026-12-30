plugins {
    id("h4oa.kotlin-jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// snippet:start install
dependencies {
    implementation("io.github.mrlarkyy:http4k-openapi-kotlinx:0.1.0-SNAPSHOT")
}
// snippet:end install

// The sample declares the published coordinates; inside this build they resolve to the module that publishes them.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.mrlarkyy:http4k-openapi-kotlinx:${project.version}")).using(project(":http4k"))
    }
}
