plugins {
    id("h4oa.reference-module")
}

// A source set of their own, so that no task runs these tests by accident: they need Docker.
val containerTest = sourceSets.create("containerTest")

// These need the running stack of reference-service/compose.yaml instead.
val endToEndTest = sourceSets.create("endToEndTest")

dependencies {
    "endToEndTestImplementation"(project(":reference-service:java-client"))
    "endToEndTestImplementation"(kotlin("test-junit5"))
    "endToEndTestImplementation"(platform(libs.junit.bom))
    "endToEndTestImplementation"(libs.postgresql)
    "endToEndTestRuntimeOnly"(libs.junit.platform.launcher)

    "containerTestImplementation"(project(":reference-service:domain"))
    "containerTestImplementation"(project(":reference-service:persistence"))
    "containerTestImplementation"(project(":reference-service:messaging"))
    "containerTestImplementation"(project(":reference-service:api"))
    "containerTestImplementation"(project(":reference-service:app"))
    "containerTestImplementation"(libs.reference.http4k.core)
    "containerTestImplementation"(platform(libs.opentelemetry.bom))
    "containerTestImplementation"(libs.opentelemetry.sdk)
    "containerTestImplementation"(libs.opentelemetry.sdk.testing)
    "containerTestImplementation"(libs.kafka.clients)
    "containerTestImplementation"(libs.testcontainers.kafka)
    // Gradle picks kotlin-test's JUnit 5 variant by itself only for the `test` source set.
    "containerTestImplementation"(kotlin("test-junit5"))
    "containerTestImplementation"(platform(libs.junit.bom))
    "containerTestImplementation"(libs.jooq)
    "containerTestImplementation"(libs.postgresql)
    "containerTestImplementation"(libs.testcontainers.postgresql)
    "containerTestRuntimeOnly"(libs.junit.platform.launcher)
}

tasks.register<Test>("containerTest") {
    description = "Runs the tests against real services in containers. Needs Docker."
    group = "verification"
    testClassesDirs = containerTest.output.classesDirs
    classpath = containerTest.runtimeClasspath
    // The containers are inputs Gradle cannot see, so a result is never reused.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}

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
tasks.named("check") { dependsOn(containerTest.classesTaskName, endToEndTest.classesTaskName) }
