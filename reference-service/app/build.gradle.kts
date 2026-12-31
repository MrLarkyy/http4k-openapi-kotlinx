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

tasks.register<JavaExec>("runLocal") {
    description = "Runs the service against the local containers until stopped. Needs Docker."
    group = "application"
    dependsOn(startLocal)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.mrlarkyy.http4k.openapi.reference.app.MainKt")
    environment(
        mapOf(
            // The throwaway credentials of compose.yaml.
            "DB_URL" to "jdbc:postgresql://127.0.0.1:15432/reference",
            "DB_USER" to "reference",
            "DB_PASSWORD" to "reference",
            "KAFKA_BOOTSTRAP_SERVERS" to "localhost:9092",
            "OTEL_EXPORTER_OTLP_ENDPOINT" to "http://127.0.0.1:4318",
            "OTEL_METRIC_EXPORT_INTERVAL" to "5000",
        ),
    )
}

tasks.register<Exec>("stopLocal") {
    description = "Removes the local containers and their data."
    group = "application"
    commandLine("docker", "compose", "--file", composeFile, "down", "--volumes")
}
