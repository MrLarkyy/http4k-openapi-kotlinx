package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.http4k.contract.openapi.v3.BodyContent
import org.http4k.contract.openapi.v3.BodyContent.FormContent
import org.http4k.contract.openapi.v3.BodyContent.OneOfSchemaContent
import org.http4k.lens.FormField
import kotlin.test.Test
import kotlin.test.assertEquals

class OneOfSchemaContentExtTest {
    private val form = FormContent(FormContent.FormSchema(mapOf(FormField.required("name").meta to emptyList())))
    private val empty = Json.parseToJsonElement("""{"oneOf":[]}""")

    @Test
    fun `forms accept any object when http4k does not have the field that holds them`() {
        val schema = union(form, form).withoutUnion(empty, examplesField = "renamed")

        assertEquals(Json.parseToJsonElement("""{"type":"object"}"""), schema)
    }

    @Test
    fun `a union without branches that does not come from forms is kept`() {
        assertEquals(empty, union().withoutUnion(empty))
    }

    private fun union(vararg examples: BodyContent) = OneOfSchemaContent<JsonElement>(examples.toList())
}
