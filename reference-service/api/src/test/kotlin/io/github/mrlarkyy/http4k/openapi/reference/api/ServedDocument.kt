package io.github.mrlarkyy.http4k.openapi.reference.api

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SchemaRegistryConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals

/** Checks a served document against the official OpenAPI 3.1 schema and against the approved golden file. */
object ServedDocument {
    private const val IRI_PREFIX = "https://spec.openapis.org/oas/"
    private const val SCHEMA_IRI = "${IRI_PREFIX}3.1/schema-base/2026-11-05"
    private const val GOLDEN = "golden/openapi.json"
    private val indented = Json { prettyPrint = true }

    fun validationErrors(document: String): List<String> {
        val config = SchemaRegistryConfig.builder().locale(Locale.ENGLISH).build()
        val registry =
            SchemaRegistry
                .builder()
                .schemaRegistryConfig(config)
                .schemaLoader { loader -> loader.block { iri -> isForeignRemote(iri.toString()) } }
                .schemas { iri -> bundled(iri) }
                .build()
        return registry
            .getSchema(SchemaLocation.of(SCHEMA_IRI))
            .validate(withoutDefaultDialect(document), InputFormat.JSON)
            .map { "${it.instanceLocation}: ${it.message}" }
            .sorted()
    }

    // The schema pins the dated dialect IRI, while the undated "base" one that http4k writes names the same dialect.
    private fun withoutDefaultDialect(document: String): String {
        val root = Json.parseToJsonElement(document).jsonObject
        val isDefault = root["jsonSchemaDialect"] == JsonPrimitive("${IRI_PREFIX}3.1/dialect/base")
        return if (isDefault) JsonObject(root - "jsonSchemaDialect").toString() else document
    }

    /**
     * Compares [document], indented for a readable diff, with the golden file as LF text. A mismatch leaves the served
     * text in `build/openapi.json`; with `-PapproveGolden=true` it replaces the golden file instead.
     */
    fun assertGolden(document: String) {
        val served = indented.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(document)) + "\n"
        if (System.getProperty("h4oa.golden.approve") == "true") {
            File("src/test/resources/$GOLDEN").apply { parentFile.mkdirs() }.writeText(served)
            return
        }
        File("build/openapi.json").writeText(served)
        val golden = checkNotNull(resource(GOLDEN)) { "The golden file $GOLDEN is missing" }
        assertEquals(golden.replace("\r\n", "\n"), served)
    }

    // References to the json-schema.org meta-schemas are answered from the validator's own jar.
    private fun isForeignRemote(iri: String): Boolean =
        (iri.startsWith("http://") || iri.startsWith("https://")) &&
            !iri.startsWith(IRI_PREFIX) &&
            !iri.startsWith("http://json-schema.org/") &&
            !iri.startsWith("https://json-schema.org/")

    private fun bundled(iri: String): String? {
        if (!iri.startsWith(IRI_PREFIX)) return null
        val path = "openapi-schemas/oas/${iri.removePrefix(IRI_PREFIX).substringBefore('#')}.json"
        return checkNotNull(resource(path)) { "Bundled OpenAPI schema $path for $iri is missing" }
    }

    private fun resource(path: String): String? =
        ServedDocument::class.java.classLoader
            .getResourceAsStream(path)
            ?.use { String(it.readAllBytes(), Charsets.UTF_8) }
}
