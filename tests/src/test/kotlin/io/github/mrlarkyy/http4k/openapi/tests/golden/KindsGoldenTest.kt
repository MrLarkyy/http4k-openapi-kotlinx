package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class KindsGoldenTest {
    @Test
    fun `kinds contract as openapi 3_0`() {
        GoldenOpenApi.verify("kinds-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `kinds contract as openapi 3_1`() {
        GoldenOpenApi.verify("kinds-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    fun `bodies with values and with nulls are valid against the 3_0 component`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0, KindsContract.encode(KindsContract.filled)))
        assertEquals(emptyList(), errors(OpenApiSpec.V3_0, KindsContract.encode(KindsContract.empty)))
    }

    @Test
    fun `bodies with values and with nulls are valid against the 3_1 component`() {
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1, KindsContract.encode(KindsContract.filled)))
        assertEquals(emptyList(), errors(OpenApiSpec.V3_1, KindsContract.encode(KindsContract.empty)))
    }

    @Test
    fun `a null for a property that is not nullable is rejected by the 3_0 component`() {
        val body = KindsContract.encode(KindsContract.filled).replace("\"string\":\"s\"", "\"string\":null")

        assertContains(errors(OpenApiSpec.V3_0, body).joinToString(), "/string")
    }

    private fun errors(
        spec: OpenApiSpec,
        body: String,
    ): List<String> = BodyValidation.errors(spec, render(spec), BodyValidation.component("Kinds"), body)

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, KindsContract.routes(), KotlinxApiRenderer(KindsContract.format))
}
