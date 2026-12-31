plugins {
    id("h4oa.reference-module")
    `java-library`
    id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
    api(project(":reference-service:domain"))
    api(project(":filters"))
    api(platform(libs.opentelemetry.bom))
    api(libs.opentelemetry.api)

    implementation(project(":http4k"))
    // Newer than the lower bound the published modules declare: the service is developed against the current release.
    implementation(libs.reference.http4k.api.openapi)
    implementation(libs.reference.http4k.format.kotlinx.serialization)
    implementation(libs.reference.http4k.ops.opentelemetry)
    implementation(libs.slf4j.api)

    testImplementation(libs.json.schema.validator)
    testImplementation(libs.opentelemetry.sdk.testing)
}

// The official OpenAPI schemas live once, next to the library tests.
tasks.processTestResources {
    from(rootProject.layout.projectDirectory.dir("tests/src/test/resources/openapi-schemas")) {
        into("openapi-schemas")
    }
}

val approveGolden = providers.gradleProperty("approveGolden").orElse("false")

tasks.withType<Test>().configureEach {
    systemProperty("h4oa.golden.approve", approveGolden.get())
    if (approveGolden.get() == "true") {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}
