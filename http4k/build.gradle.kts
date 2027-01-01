plugins {
    id("h4oa.kotlin-library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("h4oa.linkage")
}

h4oaLibrary {
    artifactId.set("http4k-openapi-kotlinx")
}

dependencies {
    api(project(":core"))
    api(libs.http4k.api.openapi)
    api(libs.http4k.format.kotlinx.serialization)
    testImplementation(libs.http4k.multipart)
}
