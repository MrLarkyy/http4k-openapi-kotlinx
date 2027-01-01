plugins {
    id("h4oa.reference-module")
}

// A source set of their own, so that no task runs these tests by accident: they need the running stack.
val endToEndTest = sourceSets.create("endToEndTest")

dependencies {
    implementation(libs.jackson.databind)

    testImplementation(libs.junit.jupiter)

    "endToEndTestImplementation"(sourceSets.main.get().output)
    "endToEndTestImplementation"(platform(libs.junit.bom))
    "endToEndTestImplementation"(libs.junit.jupiter)
    "endToEndTestRuntimeOnly"(libs.junit.platform.launcher)
}

configurations.named("endToEndTestImplementation") { extendsFrom(configurations.implementation.get()) }

tasks.register<Test>("endToEndTest") {
    description = "Runs the tests against the running stack, see reference-service/compose.yaml."
    group = "verification"
    testClassesDirs = endToEndTest.output.classesDirs
    classpath = endToEndTest.runtimeClasspath
    // The running stack is an input Gradle cannot see, so a result is never reused.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}

// Compiled with every build, run only on request.
tasks.named("check") { dependsOn(endToEndTest.classesTaskName) }
