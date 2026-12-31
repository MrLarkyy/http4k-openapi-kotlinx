package io.github.mrlarkyy.http4k.openapi.reference.api

import org.http4k.core.Method.GET
import org.http4k.core.Request
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenApiDocumentTest {
    private val api = InMemoryPorts().api()

    private fun document(): String = api(Request(GET, "/openapi.json")).bodyString()

    @Test
    fun `the served document is valid openapi 3_1`() {
        assertEquals(emptyList(), ServedDocument.validationErrors(document()))
    }

    @Test
    fun `the served document matches the approved golden file`() {
        ServedDocument.assertGolden(document())
    }

    @Test
    fun `a second request is answered with the same bytes`() {
        assertEquals(document(), document())
    }
}
