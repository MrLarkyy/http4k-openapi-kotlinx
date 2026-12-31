plugins {
    id("h4oa.reference-module")
    `java-library`
}

dependencies {
    api(project(":reference-service:persistence"))

    implementation(libs.kafka.clients)
    implementation(libs.slf4j.api)
}
