package io.github.mrlarkyy.http4k.openapi.gradle.internal

/** A document cannot be read or compared. Not a `GradleException`: the JVM that compares runs without Gradle's classes. */
internal class DocumentException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
