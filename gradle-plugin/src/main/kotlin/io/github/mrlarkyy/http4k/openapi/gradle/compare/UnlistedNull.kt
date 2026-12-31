package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * Whether an OpenAPI 3.0 schema accepts null by `nullable` without listing it in its `enum`. All instances are equal:
 * such a schema means the same as one that lists it, and only the change from listed to unlisted is reported.
 */
internal class UnlistedNull(
    val found: Boolean,
) {
    override fun equals(other: Any?): Boolean = other is UnlistedNull

    override fun hashCode(): Int = 0
}
