// snippet:start plugin
plugins {
    kotlin("jvm") version "2.4.21"
    id("io.github.mrlarkyy.http4k-openapi") version "0.1.0-SNAPSHOT"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.http4k:http4k-api-openapi:6.61.0.0")
    implementation("org.http4k:http4k-format-jackson:6.61.0.0")
}

kotlin {
    jvmToolchain(21)
}

http4kOpenApi {
    // The public function without parameters that returns the contract's HttpHandler: api() in Api.kt.
    contractProvider.set("com.example.ApiKt.api")
}
// snippet:end plugin
