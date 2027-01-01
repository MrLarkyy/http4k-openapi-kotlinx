package io.github.mrlarkyy.http4k.openapi.tests.golden

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaLimits
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlin.test.Test
import kotlin.test.assertEquals

class OmittedDefaultsTest {
    private val routes = OmittedDefaultsContract.routes()

    @Test
    fun `an omitted default is nowhere in the document whatever holds it`() {
        assertEquals(emptySet(), showingHidden(OmittedDefaultsContract.withoutHiddenDefaults()))
    }

    @Test
    fun `every holder shows the default that is not omitted`() {
        assertEquals(routes.keys, showingHidden(OmittedDefaultsContract.schemas().build()))
    }

    /** The routes whose document, rendered with [overrides], has the hidden value anywhere. */
    private fun showingHidden(overrides: SchemaOverrides): Set<String> =
        routes
            .filterValues { route ->
                val renderer = KotlinxApiRenderer(OmittedDefaultsContract.Format, SchemaLimits(), overrides)
                OmittedDefaultsContract.HIDDEN in ContractFixtures.render(OpenApiSpec.V3_1, listOf(route), renderer)
            }.keys
}
