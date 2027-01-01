package io.github.mrlarkyy.http4k.openapi.gradle.compare

/** What a comparison of two schemas found. */
internal class SchemaChanges(
    /** The changes that no earlier comparison listed. */
    val listed: List<Change>,
    /** Whether the schemas, with all that they refer to, have a breaking change, also one that was listed before. */
    val breaks: Boolean,
)
