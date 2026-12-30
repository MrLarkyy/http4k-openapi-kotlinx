import io.github.mrlarkyy.http4k.openapi.build.ForbiddenDependencyCheck

plugins {
    id("h4oa.reference-module")
}

// The domain stays free of frameworks and I/O libraries: only Kotlin itself may be on its classpaths.
val checkDomainDependencies =
    tasks.register<ForbiddenDependencyCheck>("checkDomainDependencies") {
        description = "Fails when the domain model depends on anything but Kotlin."
        group = "verification"
        subject.set(project.name)
        allowedGroups.addAll("org.jetbrains.kotlin", "org.jetbrains", project.group.toString())
        marker.set(layout.buildDirectory.file("h4oa/checkDomainDependencies.ok"))
        inspect(configurations.getByName("compileClasspath"))
        inspect(configurations.getByName("runtimeClasspath"))
    }

tasks.named("check") { dependsOn(checkDomainDependencies) }
