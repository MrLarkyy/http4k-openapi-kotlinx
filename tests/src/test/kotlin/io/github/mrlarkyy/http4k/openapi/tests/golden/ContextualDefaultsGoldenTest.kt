package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaLimits
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.Test

class ContextualDefaultsGoldenTest {
    @Test
    fun `contextual defaults contract as openapi 3_0`() {
        GoldenOpenApi.verify("contextual-defaults-3.0", OpenApiSpec.V3_0, { render(OpenApiSpec.V3_0) })
    }

    @Test
    fun `contextual defaults contract as openapi 3_1`() {
        GoldenOpenApi.verify("contextual-defaults-3.1", OpenApiSpec.V3_1, { render(OpenApiSpec.V3_1) })
    }

    @Test
    @EnabledIfSystemProperty(named = "h4oa.matrix.entry", matches = "current|newest")
    fun `contextual defaults contract as openapi 3_2`() {
        GoldenOpenApi.verify("contextual-defaults-3.2", OpenApiSpec.V3_2, { render(OpenApiSpec.V3_2) })
    }

    private fun render(spec: OpenApiSpec): String =
        ContractFixtures.render(
            spec,
            ContextualDefaultsContract.routes(),
            KotlinxApiRenderer(ContextualDefaultsContract.format, SchemaLimits(), ContextualDefaultsContract.overrides),
        )
}
