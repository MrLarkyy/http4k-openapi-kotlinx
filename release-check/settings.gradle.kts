// A build of its own that uses the published artifacts as a user does, see RELEASING.md.
dependencyResolutionManagement {
    repositories {
        // The group under test comes from the release repository only, never from Central or a local Maven cache.
        exclusiveContent {
            forRepository { maven { url = uri("../build/release-repository") } }
            filter { includeGroup("io.github.mrlarkyy") }
        }
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "release-check"
