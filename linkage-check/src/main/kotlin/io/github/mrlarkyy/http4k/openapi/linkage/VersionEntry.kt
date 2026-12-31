package io.github.mrlarkyy.http4k.openapi.linkage

/** The version-matrix entry a test task runs: its label and the library versions it claims. */
data class VersionEntry(
    val name: String,
    val http4k: String,
    val serialization: String,
) {
    override fun toString(): String = "$name (http4k $http4k, kotlinx.serialization $serialization)"

    /** Reads the entry of the running test task. */
    companion object {
        /** The entry from the system properties the version-matrix build wiring sets; fails when one is missing. */
        fun current(property: (String) -> String? = System::getProperty): VersionEntry {
            fun required(name: String): String =
                checkNotNull(property(name)) { "System property $name is not set; the version-matrix build wiring is lost" }

            return VersionEntry(
                required("h4oa.matrix.entry"),
                required("h4oa.http4k.version"),
                required("h4oa.serialization.version"),
            )
        }
    }
}
