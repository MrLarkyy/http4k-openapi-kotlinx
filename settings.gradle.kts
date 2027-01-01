pluginManagement {
    includeBuild("build-logic")
}

plugins {
    // The version catalog is not available in settings plugins, so the version is literal here.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "http4k-openapi-kotlinx"

include(":filters")
include(":core", ":http4k", ":tests")
include(":linkage-check")
include(":gradle-plugin")
include(":samples:java", ":samples:kotlin")

// Unpublished example service, see reference-service/README.md.
include(":reference-service:domain")
include(":reference-service:persistence")
include(":reference-service:messaging")
include(":reference-service:api")
include(":reference-service:app")
include(":reference-service:container-tests")
include(":reference-service:java-client")
