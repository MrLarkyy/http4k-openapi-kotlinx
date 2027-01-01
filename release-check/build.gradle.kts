plugins {
    kotlin("jvm") version libs.versions.kotlin.asProvider()
    kotlin("plugin.serialization") version libs.versions.kotlin.asProvider()
}

dependencies {
    // The line that the README gives to users.
    implementation("io.github.mrlarkyy:http4k-openapi-kotlinx:0.1.0-SNAPSHOT")

    testImplementation(kotlin("test"))
    testImplementation(platform(libs.junit.bom))
    testRuntimeOnly(libs.junit.platform.launcher)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
}

// The quick start of the Kotlin sample and its test; the README snippets need the repository around them.
val sample = file("../samples/kotlin/src")

sourceSets {
    main {
        kotlin.setSrcDirs(listOf(sample.resolve("main/kotlin")))
    }
    test {
        kotlin.setSrcDirs(listOf(sample.resolve("test/kotlin")))
        kotlin.exclude("**/samples/readme/**")
        resources.setSrcDirs(listOf(sample.resolve("test/resources")))
    }
}

// The filter samples get a suite of their own: nothing but the filters library is on its classpath, so a wrong POM
// cannot hide behind the dependencies of the other library. The contract sample needs http4k-api-openapi, which the
// library leaves to its user.
val filtersSample = file("../samples/filters/src")

testing {
    suites {
        register<JvmTestSuite>("filtersTest") {
            useJUnitJupiter(libs.versions.junit.get())
            sources {
                kotlin.setSrcDirs(listOf(filtersSample.resolve("main/kotlin"), filtersSample.resolve("test/kotlin")))
                kotlin.exclude("**/contract/**")
            }
        }
    }
}

dependencies {
    "filtersTestImplementation"("io.github.mrlarkyy:http4k-api-extras:0.1.0-SNAPSHOT")
    // Kotlin infers this binding of kotlin-test only for the default test suite.
    "filtersTestImplementation"(kotlin("test-junit5"))
}

tasks.test {
    useJUnitPlatform()
    dependsOn(testing.suites.named("filtersTest"))
}
