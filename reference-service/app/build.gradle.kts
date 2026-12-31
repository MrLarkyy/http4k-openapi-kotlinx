import java.util.Properties

plugins {
    id("h4oa.reference-module")
}

dependencies {
    implementation(project(":reference-service:api"))
    implementation(project(":reference-service:persistence"))
    implementation(project(":reference-service:messaging"))

    implementation(libs.reference.http4k.server.jetty)
    implementation(platform(libs.opentelemetry.bom))
    implementation(platform(libs.opentelemetry.instrumentation.bom.alpha))
    implementation(libs.opentelemetry.sdk)
    implementation(libs.opentelemetry.exporter.otlp)
    implementation(libs.opentelemetry.jdbc)
    implementation(libs.hikaricp)
    implementation(libs.postgresql)
    implementation(libs.slf4j.api)
    implementation(libs.jul.to.slf4j)
    runtimeOnly(libs.logback.classic)
    runtimeOnly(libs.opentelemetry.logback.mdc)
    implementation(libs.opentelemetry.sdk.autoconfigure)

    testImplementation(libs.kotlinx.serialization.json)
}

val composeFile =
    layout.projectDirectory
        .file("../local/compose.yaml")
        .asFile.absolutePath

val startLocal =
    tasks.register<Exec>("startLocal") {
        description = "Starts Postgres, Kafka and Grafana in containers and waits until they are healthy."
        commandLine("docker", "compose", "--file", composeFile, "up", "--detach", "--wait")
    }

// One file for runLocal and the test of its telemetry, so the two cannot differ.
val runLocalEnvironmentFile = layout.projectDirectory.file("../local/run-local.properties")

val runLocalEnvironment =
    providers.fileContents(runLocalEnvironmentFile).asText.map { text ->
        val properties = Properties().apply { load(text.reader()) }
        properties.stringPropertyNames().associateWith(properties::getProperty)
    }

tasks.test {
    inputs.file(runLocalEnvironmentFile)
}

tasks.register<JavaExec>("runLocal") {
    description = "Runs the service against the local containers until stopped. Needs Docker."
    group = "application"
    dependsOn(startLocal)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.mrlarkyy.http4k.openapi.reference.app.MainKt")
    environment(runLocalEnvironment.get())
}

tasks.register<Exec>("stopLocal") {
    description = "Removes the local containers and their data."
    group = "application"
    commandLine("docker", "compose", "--file", composeFile, "down", "--volumes")
}
