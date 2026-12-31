package io.github.mrlarkyy.http4k.openapi.tests.golden

import org.http4k.contract.openapi.OpenApiVersion

/**
 * The OpenAPI versions the golden tests can render and validate. [schemaIri] is the schema that also checks Schema
 * Objects against the OpenAPI dialect [dialectIri]; [anyDialectSchemaIri], when set, validates documents that declare
 * a dialect from elsewhere, whose Schema Objects the OpenAPI dialect cannot judge. [firstEntry] is the lowest matrix
 * entry whose http4k can render the version, and [http4k] is `null` on the entries below it.
 *
 * The http4k constant of 3.2 is looked up by name because the lowest supported http4k does not have it, so a direct
 * reference would not link there.
 */
enum class OpenApiSpec(
    val http4k: OpenApiVersion?,
    val versionPrefix: String,
    val schemaIri: String,
    val anyDialectSchemaIri: String? = null,
    val dialectIri: String? = null,
    val firstEntry: MatrixEntry = MatrixEntry.LOWEST,
) {
    V3_0(OpenApiVersion._3_0_0, "3.0.", "https://spec.openapis.org/oas/3.0/schema/2024-10-18"),
    V3_1(
        OpenApiVersion._3_1_0,
        "3.1.",
        "https://spec.openapis.org/oas/3.1/schema-base/2026-11-05",
        "https://spec.openapis.org/oas/3.1/schema/2026-11-05",
        "https://spec.openapis.org/oas/3.1/dialect/2024-11-10",
    ),
    V3_2(
        OpenApiVersion.entries.find { it.name == "_3_2_0" },
        "3.2.",
        "https://spec.openapis.org/oas/3.2/schema-base/2025-11-23",
        "https://spec.openapis.org/oas/3.2/schema/2025-11-23",
        "https://spec.openapis.org/oas/3.2/dialect/2025-09-17",
        MatrixEntry.CURRENT,
    ),
    ;

    companion object {
        /** The versions that the http4k of [entry] can render. */
        fun supportedBy(entry: MatrixEntry): List<OpenApiSpec> = entries.filter { it.firstEntry <= entry }
    }
}
