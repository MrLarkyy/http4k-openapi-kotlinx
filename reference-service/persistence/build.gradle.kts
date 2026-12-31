plugins {
    id("h4oa.reference-module")
    `java-library`
    id("org.jetbrains.kotlin.plugin.serialization")
}

val jooqCodegen = configurations.create("jooqCodegen")

dependencies {
    api(project(":reference-service:domain"))

    implementation(libs.jooq)
    implementation(libs.flyway.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.opentelemetry.bom))
    implementation(libs.opentelemetry.api)
    runtimeOnly(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)

    jooqCodegen(libs.jooq.codegen)
    jooqCodegen(libs.jooq.meta.extensions)
}

// The migrations are the single source of the schema: the jOOQ classes are generated from them on every change.
val generateJooq =
    tasks.register<JavaExec>("generateJooq") {
        description = "Generates the jOOQ classes from the Flyway migrations."
        classpath = jooqCodegen
        mainClass.set("org.jooq.codegen.GenerationTool")
        workingDir = projectDir
        args("jooq-codegen.xml")
        inputs.file("jooq-codegen.xml").withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.dir("src/main/resources/db/migration").withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.dir(layout.buildDirectory.dir("generated/jooq"))
        outputs.cacheIf { true }
    }

// The task, not its directory, so that everything reading the sources depends on the generation.
sourceSets.main { java.srcDir(generateJooq) }
