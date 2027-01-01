// What Maven Central requires of every published module: sources and Javadoc jars, the POM and signatures.
plugins {
    id("h4oa.kotlin-jvm")
    `maven-publish`
    signing
}

java {
    withSourcesJar()
    withJavadocJar()
}

// Kotlin sources give the Javadoc task nothing, and Central accepts a jar that holds a README instead.
tasks.named<Jar>("javadocJar") {
    from(rootDir.resolve("README.md"))
}

publishing {
    repositories {
        // The upload bundle of a release, see RELEASING.md. It needs no credentials.
        maven {
            name = "release"
            url = uri(rootDir.resolve("build/release-repository"))
        }
    }
    // Every publication, including those that other plugins create later.
    publications.withType<MavenPublication>().configureEach {
        pom {
            // A convention, so that a module with another purpose can set its own description.
            description.convention("OpenAPI documents for http4k contracts, generated from kotlinx.serialization descriptors.")
            url.set("https://github.com/MrLarkyy/http4k-openapi-kotlinx")
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
            }
            scm {
                url.set("https://github.com/MrLarkyy/http4k-openapi-kotlinx")
                connection.set("scm:git:https://github.com/MrLarkyy/http4k-openapi-kotlinx.git")
                developerConnection.set("scm:git:ssh://git@github.com/MrLarkyy/http4k-openapi-kotlinx.git")
            }
            developers {
                developer {
                    id.set("MrLarkyy")
                    name.set("MrLarkyy")
                    url.set("https://github.com/MrLarkyy")
                }
            }
        }
    }
}

// The key comes from the environment only, so that no committed or user-wide Gradle property can supply it.
signing {
    val key = providers.environmentVariable("SIGNING_KEY")
    isRequired = key.isPresent
    if (key.isPresent) {
        useInMemoryPgpKeys(key.get(), providers.environmentVariable("SIGNING_PASSWORD").orNull)
        sign(publishing.publications)
    }
}

// Only with a key: the Gradle plugin publishing plugin adds Sign tasks also without one, and a build that has no key
// has none to store, so it keeps its configuration cache.
if (providers.environmentVariable("SIGNING_KEY").isPresent) {
    tasks.withType<Sign>().configureEach {
        notCompatibleWithConfigurationCache("The signing key must not be stored in the configuration cache.")
    }
}
