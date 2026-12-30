plugins {
    id("h4oa.kotlin-jvm")
}

kotlin {
    // Without it this module lifts kotlin-stdlib above the lowest supported version on the test classpaths that use it.
    coreLibrariesVersion =
        libs.versions.kotlin.stdlib.lowest
            .get()
}

dependencies {
    api(libs.asm)
}
