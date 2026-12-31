plugins {
    id("h4oa.kotlin-library")
}

h4oaLibrary {
    artifactId.set("http4k-api-extras")
}

dependencies {
    api(libs.http4k.core)
    // Only ProblemErrorResponseRenderer needs it; users of contracts already have it.
    compileOnly(libs.http4k.api.openapi)

    testImplementation(libs.http4k.api.openapi)
    testImplementation(libs.http4k.multipart)
}

publishing.publications.withType<MavenPublication>().configureEach {
    pom.description.set("Server and client filters for http4k.")
}

// Not released yet: a release of the library modules must not publish this artifact.
tasks.withType<AbstractPublishToMaven>().configureEach {
    enabled = false
}
