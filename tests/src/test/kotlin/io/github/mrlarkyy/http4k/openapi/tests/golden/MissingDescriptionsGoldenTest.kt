package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import org.http4k.format.KotlinxSerialization
import kotlin.test.Test

class MissingDescriptionsGoldenTest {
    @Test
    fun `contract without descriptions as openapi 3_0`() {
        GoldenOpenApi.verify("missing-descriptions-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `contract without descriptions as openapi 3_1`() {
        GoldenOpenApi.verify("missing-descriptions-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(spec, MissingDescriptionsContract.routes(), KotlinxApiRenderer(KotlinxSerialization))
}
