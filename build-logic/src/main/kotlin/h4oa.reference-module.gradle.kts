import io.github.mrlarkyy.http4k.openapi.build.ReferenceService

plugins {
    id("h4oa.kotlin-jvm")
}

group = ReferenceService.GROUP

kotlin {
    explicitApi()
}

pluginManager.withPlugin("maven-publish") {
    throw GradleException("$path applies maven-publish, but reference modules are never published.")
}
