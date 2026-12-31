package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property

/**
 * Configuration of the `http4kOpenApi` block.
 *
 * ```kotlin
 * http4kOpenApi {
 *     // A public function without parameters that returns the contract's HttpHandler, here `api()` in Api.kt.
 *     contractProvider.set("com.example.ApiKt.api")
 * }
 * ```
 */
public abstract class Http4kOpenApiExtension {
    /**
     * Fully qualified name of a public function without parameters that returns the contract's `HttpHandler`: a top
     * level function (`com.example.ApiKt.api` for `api()` in `Api.kt`), a member of an `object` or a `@JvmStatic`
     * function. It runs in a separate JVM.
     */
    public abstract val contractProvider: Property<String>

    /** The contract's `descriptionPath`, `/openapi.json` by default. */
    public abstract val documentPath: Property<String>

    /** Classpath of the contract. Holds the runtime classpath of the main source set once `java` is applied. */
    public abstract val runtimeClasspath: ConfigurableFileCollection

    /** The generated document, `build/openapi/openapi.json` by default. */
    public abstract val outputFile: RegularFileProperty

    /** The approved document to compare against, `openapi/baseline.json` by default. */
    public abstract val baselineFile: RegularFileProperty
}
