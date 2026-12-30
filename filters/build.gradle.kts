plugins {
    id("h4oa.kotlin-library")
}

h4oaLibrary {
    artifactId.set("http4k-api-extras")
}

dependencies {
    api(libs.http4k.core)
}

publishing.publications.withType<MavenPublication>().configureEach {
    pom.description.set("Server filters for http4k.")
}

// Not released yet: a release of the library modules must not publish this artifact.
tasks.withType<AbstractPublishToMaven>().configureEach {
    enabled = false
}
