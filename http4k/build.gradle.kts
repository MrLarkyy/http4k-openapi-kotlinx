plugins {
    id("h4oa.kotlin-library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("h4oa.linkage")
    alias(libs.plugins.jmh)
}

h4oaLibrary {
    artifactId.set("http4k-openapi-kotlinx")
}

jmh {
    jmhVersion.set(libs.versions.jmh.asProvider())
    resultFormat.set("JSON")
    resultsFile.set(layout.buildDirectory.file("reports/jmh/results.json"))
    humanOutputFile.set(layout.buildDirectory.file("reports/jmh/human.txt"))
    profilers.add("gc")
    // Otherwise a benchmark that throws leaves empty results behind a successful build.
    failOnError.set(true)
    val only =
        providers
            .gradleProperty("jmhIncludes")
            .orNull
    if (only != null) includes.add(only)
}

// The jmh source set compiles only for a benchmark run otherwise, so a broken benchmark would go unnoticed.
tasks.named("check") { dependsOn("jmhClasses") }

tasks.register<Test>("benchmarkTest") {
    group = "verification"
    description = "Runs the speed tests tagged benchmark, which check leaves out."
    val tests = sourceSets.test.get()
    testClassesDirs = tests.output.classesDirs
    classpath = tests.runtimeClasspath
}

dependencies {
    api(libs.kotlinx.serialization.core)
    api(libs.http4k.api.openapi)
    api(libs.http4k.format.kotlinx.serialization)
    testImplementation(libs.http4k.multipart)
}
