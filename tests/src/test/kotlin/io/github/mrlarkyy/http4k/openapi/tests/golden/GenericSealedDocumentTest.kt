package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import org.http4k.format.KotlinxSerialization
import kotlin.test.Test
import kotlin.test.assertEquals

class GenericSealedDocumentTest {
    @Test
    fun `the 3_0 document of generic sealed types is valid`() {
        OpenApiValidator.validate(OpenApiSpec.V3_0, render(OpenApiSpec.V3_0))
    }

    @Test
    fun `the 3_1 document of generic sealed types is valid`() {
        OpenApiValidator.validate(OpenApiSpec.V3_1, render(OpenApiSpec.V3_1))
    }

    @Test
    fun `the encoded bodies are valid against their 3_0 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0))
    }

    @Test
    fun `the encoded bodies are valid against their 3_1 schemas`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1))
    }

    @Test
    fun `the encoded bodies hold the values of the dropped type arguments`() {
        val bodies = GenericSealedContract.answers().associate { it.component to it.body }

        assertEquals("""{"envelope":{"outcome":{"type":"ok","value":5}}}""", bodies["IntEnvelope"])
        assertEquals(
            """{"holder":{"search":{"type":"found","page":{"items":[5,6],"first":5}}}}""",
            bodies["HeldSearch"],
        )
    }

    private fun errors(spec: OpenApiSpec): List<String> {
        val document = render(spec)
        return GenericSealedContract.answers().flatMap { answer ->
            BodyValidation
                .errors(spec, document, BodyValidation.component(answer.component), answer.body)
                .map { "${answer.component}$it" }
        }
    }

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(
            spec,
            GenericSealedContract.answers().map { it.route },
            KotlinxApiRenderer(KotlinxSerialization),
        )
}
