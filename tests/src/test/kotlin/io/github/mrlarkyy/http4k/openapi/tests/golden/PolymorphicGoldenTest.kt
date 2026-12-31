package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlin.test.Test
import kotlin.test.assertEquals

class PolymorphicGoldenTest {
    @Test
    fun `polymorphic contract as openapi 3_0`() {
        GoldenOpenApi.verify("polymorphic-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `polymorphic contract as openapi 3_1`() {
        GoldenOpenApi.verify("polymorphic-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `the encoded example is valid against its 3_0 component`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0))
    }

    @Test
    fun `the encoded example is valid against its 3_1 component`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1))
    }

    private fun errors(spec: OpenApiSpec): List<String> =
        BodyValidation.errors(
            spec,
            render(spec),
            BodyValidation.component("Drawing"),
            PolymorphicContract.format.asFormatString(PolymorphicContract.drawing),
        )

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, PolymorphicContract.routes(), KotlinxApiRenderer(PolymorphicContract.format))
}
