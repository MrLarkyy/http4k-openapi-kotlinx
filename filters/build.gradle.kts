plugins {
    id("h4oa.kotlin-library")
    id("h4oa.linkage")
}

h4oaLibrary {
    artifactId.set("http4k-api-extras")
}

dependencies {
    api(libs.http4k.core)
    // Only ProblemErrorResponseRenderer needs it; users of contracts already have it.
    compileOnly(libs.http4k.api.openapi)

    testImplementation(libs.http4k.api.openapi)
    testImplementation(libs.http4k.format.kotlinx.serialization)
    testImplementation(libs.http4k.multipart)
}

// The README snippets are compiled and run here, so that they hold on every matrix entry.
sourceSets.test {
    kotlin.srcDir("../samples/filters/src/main/kotlin")
    kotlin.srcDir("../samples/filters/src/test/kotlin")
}

// ReadmeVersionsTest reads the README. Without it as an input a changed README leaves the tests up to date.
tasks.withType<Test>().configureEach {
    inputs
        .file(rootProject.file("README.md"))
        .withPropertyName("readme")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

publishing.publications.withType<MavenPublication>().configureEach {
    pom.description.set("Server and client filters for http4k.")
}
