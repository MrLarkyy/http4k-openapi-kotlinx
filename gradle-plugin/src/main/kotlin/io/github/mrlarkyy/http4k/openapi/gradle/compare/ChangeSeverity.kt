package io.github.mrlarkyy.http4k.openapi.gradle.compare

/** Whether a client written against the baseline document may stop working. */
internal enum class ChangeSeverity {
    BREAKING,
    COMPATIBLE,

    /** A part that differs and that the comparison does not judge. */
    NOT_COMPARED,
}
