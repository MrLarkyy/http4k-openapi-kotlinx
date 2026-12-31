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

tasks.test {
    useJUnitPlatform()
}
