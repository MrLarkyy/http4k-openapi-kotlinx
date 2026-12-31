package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import org.http4k.format.KotlinxSerialization
import kotlin.test.Test
import kotlin.test.assertEquals

class CollectionsGoldenTest {
    @Test
    fun `collections contract as openapi 3_0`() {
        GoldenOpenApi.verify("collections-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `collections contract as openapi 3_1`() {
        GoldenOpenApi.verify("collections-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `the encoded bodies are valid against their 3_0 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0))
    }

    @Test
    fun `the encoded bodies are valid against their 3_1 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1))
    }

    private fun errors(spec: OpenApiSpec): List<String> {
        val document = render(spec)
        val item = BodyValidation.component("Item")
        return BodyValidation.errors(spec, document, BodyValidation.component("Catalog"), CollectionsContract.encodedCatalog()) +
            BodyValidation.errors(spec, document, """{"type":"array","items":$item}""", CollectionsContract.encodedItems()) +
            BodyValidation.errors(spec, document, item, CollectionsContract.encodedItem())
    }

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, CollectionsContract.routes(), KotlinxApiRenderer(KotlinxSerialization))
}
