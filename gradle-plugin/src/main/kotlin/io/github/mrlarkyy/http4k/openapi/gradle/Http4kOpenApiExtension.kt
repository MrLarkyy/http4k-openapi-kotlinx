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
     * function. It runs in a separate JVM whose working directory is the project directory.
     *
     * What it reads beyond its classpath, such as environment variables or project files, is not an input of
     * `generateOpenApi` until it is declared with `inputs.property` or `inputs.file`; see [GenerateOpenApiTask].
     */
    public abstract val contractProvider: Property<String>

    /**
     * The path the returned handler serves the document at: the contract's `descriptionPath`, `/openapi.json` by
     * default. For a contract mounted under a prefix it is the full path, such as `/api/openapi.json`.
     */
    public abstract val documentPath: Property<String>

    /** Classpath of the contract. Holds the runtime classpath of the main source set once `java` is applied. */
    public abstract val runtimeClasspath: ConfigurableFileCollection

    /**
     * The generated document, `build/openapi/openapi.json` by default. `generateOpenApi` replaces it, so it fails
     * without touching the file when it is the [baselineFile].
     */
    public abstract val outputFile: RegularFileProperty

    /**
     * The approved document to compare against, `openapi/baseline.json` by default. It must be another file than the
     * [outputFile], else `generateOpenApi` and `checkOpenApi` fail. A task that writes it runs before both of them;
     * `updateOpenApiBaseline` ([UpdateOpenApiBaselineTask]) replaces it only when asked for. See [CheckOpenApiTask] for
     * what is not compared.
     */
    public abstract val baselineFile: RegularFileProperty

    /**
     * Where `checkOpenApi` lists every difference from the baseline, `build/reports/openapi/changes.txt` by default.
     * Another file than the [baselineFile] and the [outputFile].
     */
    public abstract val reportFile: RegularFileProperty
}
