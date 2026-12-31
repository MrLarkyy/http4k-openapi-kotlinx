package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import org.http4k.contract.ContractRoute
import org.http4k.format.KotlinxSerialization
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The collections, kinds, polymorphic and generic sealed contracts as OpenAPI 3.2, which http4k 6.0.0.0, the lowest
 * matrix entry, does not have.
 */
@EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
class OpenApi32ContractsTest {
    @Test
    fun `collections contract as openapi 3_2`() {
        GoldenOpenApi.verify("collections-3.2", OpenApiSpec.V3_2, { collections() })
    }

    @Test
    fun `kinds contract as openapi 3_2`() {
        GoldenOpenApi.verify("kinds-3.2", OpenApiSpec.V3_2, { kinds() })
    }

    @Test
    fun `polymorphic contract as openapi 3_2`() {
        GoldenOpenApi.verify("polymorphic-3.2", OpenApiSpec.V3_2, { polymorphic() })
    }

    @Test
    fun `the 3_2 document of generic sealed types is valid`() {
        OpenApiValidator.validate(OpenApiSpec.V3_2, genericSealed())
    }

    @Test
    fun `the encoded collection bodies are valid against their 3_2 schemas`() {
        val document = collections()
        val item = BodyValidation.component("Item")

        val errors =
            errors(document, BodyValidation.component("Catalog"), CollectionsContract.encodedCatalog()) +
                errors(document, """{"type":"array","items":$item}""", CollectionsContract.encodedItems()) +
                errors(document, item, CollectionsContract.encodedItem())

        assertEquals(emptyList(), errors)
    }

    @Test
    fun `bodies with values and with nulls are valid against the 3_2 component`() {
        val document = kinds()
        val component = BodyValidation.component("Kinds")

        val errors =
            errors(document, component, KindsContract.encode(KindsContract.filled)) +
                errors(document, component, KindsContract.encode(KindsContract.empty))

        assertEquals(emptyList(), errors)
    }

    @Test
    fun `the encoded polymorphic example is valid against its 3_2 component`() {
        val body = PolymorphicContract.format.asFormatString(PolymorphicContract.drawing)

        assertEquals(emptyList(), errors(polymorphic(), BodyValidation.component("Drawing"), body))
    }

    @Test
    fun `the encoded generic sealed bodies are valid against their 3_2 schemas`() {
        val document = genericSealed()

        val errors =
            GenericSealedContract.answers().flatMap { answer ->
                errors(document, BodyValidation.component(answer.component), answer.body)
                    .map { "${answer.component}$it" }
            }

        assertEquals(emptyList(), errors)
    }

    private fun errors(
        document: String,
        schema: String,
        body: String,
    ): List<String> = BodyValidation.errors(OpenApiSpec.V3_2, document, schema, body)

    private fun collections(): String = render(CollectionsContract.routes(), KotlinxApiRenderer(KotlinxSerialization))

    private fun kinds(): String = render(KindsContract.routes(), KotlinxApiRenderer(KindsContract.format))

    private fun polymorphic(): String = render(PolymorphicContract.routes(), KotlinxApiRenderer(PolymorphicContract.format))

    private fun genericSealed(): String = render(GenericSealedContract.answers().map { it.route }, KotlinxApiRenderer(KotlinxSerialization))

    private fun render(
        routes: List<ContractRoute>,
        renderer: KotlinxApiRenderer,
    ): String = ContractFixtures.render(OpenApiSpec.V3_2, routes, renderer)
}
