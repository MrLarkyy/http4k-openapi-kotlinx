plugins {
    id("h4oa.kotlin-jvm")
    id("h4oa.version-matrix")
}

dependencies {
    testImplementation(project(":linkage-check"))
}

tasks.withType<Test>().configureEach {
    val main = sourceSets.main.get()
    val mainClasses = main.output.classesDirs
    val kotlin = main.extensions.getByName("kotlin") as SourceDirectorySet
    // Resources are not counted: a module with source files must have produced class files.
    val mainSources = files(main.java, kotlin.asFileTree.matching { include("**/*.kt", "**/*.java") })
    inputs
        .files(mainClasses)
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .files(mainSources)
        .withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dh4oa.linkage.classes=" + mainClasses.files.joinToString(File.pathSeparator) { it.absolutePath },
                "-Dh4oa.linkage.sources=" + mainSources.files.size,
            )
        },
    )
}
