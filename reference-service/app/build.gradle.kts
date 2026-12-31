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
}
