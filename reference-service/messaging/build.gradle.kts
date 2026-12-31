plugins {
    id("h4oa.reference-module")
    `java-library`
}

dependencies {
    api(project(":reference-service:persistence"))
    api(platform(libs.opentelemetry.bom))
    api(libs.opentelemetry.api)

    implementation(libs.kafka.clients)
    implementation(libs.slf4j.api)

    testImplementation(libs.jooq)
    testImplementation(libs.logback.classic)
    testImplementation(libs.opentelemetry.sdk.testing)
}
