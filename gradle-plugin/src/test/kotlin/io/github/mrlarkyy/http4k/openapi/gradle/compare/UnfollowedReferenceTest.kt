package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/** A reference that is not followed must not hide a breaking change of what it leads to. */
class UnfollowedReferenceTest {
    /**
     * The [path] item stays the same while the [baseline] components become the [current] ones; [reference] is the
     * place of the reference that is reported as not followed, if any.
     */
    private data class Row(
        val name: String,
        val path: String,
        val baseline: String,
        val current: String,
        val reference: String?,
    )

    private fun document(
        path: String,
        components: String,
    ): JsonObject =
        Json.parseToJsonElement(
            """{"openapi":"3.2.0","${'$'}self":"https://h.invalid/api","paths":{"/a":$path},"components":{$components}}""",
        ) as JsonObject

    private fun ref(target: String): String = """{"${'$'}ref":"$target"}"""

    private fun ok(response: String): String = """{"get":{"responses":{"200":$response}}}"""

    private fun json(schema: String): String = """{"content":{"application/json":{"schema":$schema}}}"""

    private val withX = """"properties":{"x":{}}"""
    private val media = "/paths/~1a/get/responses/200/content/application~1json"

    /** A union of the component [branch] alone, with a discriminator that maps a value to [mapped]. */
    private fun union(
        branch: String,
        mapped: String,
    ): String = """{"oneOf":[${ref("#/components/schemas/$branch")}],"discriminator":{"propertyName":"k","mapping":{"v":"$mapped"}}}"""

    /** Property `x` of schema `B` is removed, which has the [members] and which [schema] leads to. */
    private fun removedProperty(
        name: String,
        schema: String,
        members: String,
        others: String = ""","A":{}""",
        reference: String = "$media/schema/${'$'}ref",
    ) = Row(
        name,
        ok(json(schema)),
        """"schemas":{"B":{$members,$withX}$others}""",
        """"schemas":{"B":{$members}$others}""",
        reference,
    )

    /** [removedProperty] where schema `A` with the id `https://h.invalid/a` refers to `b`, and `B` has the [id]. */
    private fun fromScope(id: String) =
        removedProperty(
            "a relative reference to the id $id",
            ref("#/components/schemas/A"),
            """"${'$'}id":"$id"""",
            ""","A":{"${'$'}id":"https://h.invalid/a","items":${ref("b")}}""",
            "/components/schemas/A/items/${'$'}ref",
        )

    private val schemas =
        listOf(
            removedProperty("a dot segment in a reference outside every id", ref("./b"), """"${'$'}id":"b""""),
            removedProperty(
                "a reference by the document's own URI",
                ref("https://h.invalid/api#/components/schemas/B"),
                """"type":"object"""",
            ),
            removedProperty(
                "a dynamic reference",
                """{"${'$'}dynamicRef":"#n"}""",
                """"${'$'}dynamicAnchor":"n"""",
                reference = "$media/schema/${'$'}dynamicRef",
            ),
            removedProperty(
                "a recursive reference",
                """{"${'$'}recursiveRef":"#"}""",
                """"${'$'}recursiveAnchor":true""",
                reference = "$media/schema/${'$'}recursiveRef",
            ),
            removedProperty(
                "a reference under an unknown keyword",
                """{"not":${ref("./b")}}""",
                """"${'$'}id":"b"""",
                reference = "$media/schema/not/${'$'}ref",
            ),
            removedProperty(
                "a subtype that only its base leads to",
                """{"discriminator":{"propertyName":"kind"}}""",
                """"type":"object"""",
                reference = "$media/schema/discriminator",
            ),
            removedProperty(
                "a subtype that only the mapping leads to",
                union("A", "B"),
                """"type":"object"""",
                reference = "$media/schema/discriminator",
            ),
            removedProperty(
                "a subtype that only the default mapping leads to",
                """{"oneOf":[${ref("#/components/schemas/A")}],"discriminator":{"propertyName":"k","defaultMapping":"B"}}""",
                """"type":"object"""",
                reference = "$media/schema/discriminator",
            ),
            removedProperty(
                "a subtype that a discriminator without a property name leads to",
                """{"discriminator":{"mapping":{"v":"B"}}}""",
                """"type":"object"""",
                reference = "$media/schema/discriminator",
            ),
            fromScope("https://h.invalid/./b"),
            fromScope("https://h.invalid/x/../b"),
            fromScope("HTTPS://h.invalid/b"),
            Row(
                "a reference that is no valid URI",
                ok(json(ref("#/components/schemas/A"))),
                """"schemas":{"A":{"${'$'}id":"https://h.invalid/a","items":${ref("b#/\$defs/P<I>")}},
                    "B":{"${'$'}id":"https://h.invalid/b","${'$'}defs":{"P<I>":{"type":"string"}}}}""",
                """"schemas":{"A":{"${'$'}id":"https://h.invalid/a","items":${ref("b#/\$defs/P<I>")}},
                    "B":{"${'$'}id":"https://h.invalid/b","${'$'}defs":{"P<I>":{"type":"integer"}}}}""",
                "/components/schemas/A/items/${'$'}ref",
            ),
            Row(
                "a changed description",
                ok(json(ref("./b"))),
                """"schemas":{"B":{"description":"a"}}""",
                """"schemas":{"B":{"description":"b"}}""",
                "$media/schema/${'$'}ref",
            ),
            Row(
                "a reference that only the generated document holds",
                ok(json(ref("#/components/schemas/B"))),
                """"schemas":{"B":{}}""",
                """"schemas":{"B":{"items":${ref("./b")}}}""",
                "/components/schemas/B/items/${'$'}ref",
            ),
        )

    private val unaffected =
        listOf(
            Row("unchanged schemas", ok(json(ref("./b"))), """"schemas":{"B":{$withX}}""", """"schemas":{"B":{$withX}}""", null),
            Row(
                "a changed schema nothing uses, without such a reference",
                ok(json("{}")),
                """"schemas":{"B":{$withX}}""",
                """"schemas":{"B":{}}""",
                null,
            ),
            Row(
                "a property called discriminator",
                ok(json("""{"properties":{"discriminator":{"type":"string"}}}""")),
                """"schemas":{"B":{$withX}}""",
                """"schemas":{"B":{}}""",
                null,
            ),
            Row(
                "a discriminator whose mapping names the branches",
                ok(json(union("B", "#/components/schemas/B"))),
                """"schemas":{"B":{$withX}}""",
                """"schemas":{"B":{}}""",
                null,
            ),
        )

    /** Nothing uses `B`, which changes, so only a reference that is not followed makes [path] breaking. */
    private fun unused(
        name: String,
        path: String,
        reference: String?,
        others: String = "",
    ) = Row(name, path, """"schemas":{"B":{$withX}$others}""", """"schemas":{"B":{}$others}""", reference)

    private val external = ref("x.json")

    private val data =
        listOf(
            unused("a reference as an example", ok(json("""{"example":$external}""")), null),
            unused("a reference as a named example", ok("""{"content":{"a/b":{"examples":{"e":{"value":$external}}}}}"""), null),
            unused("a dynamic reference as a default", ok(json("""{"default":{"${'$'}dynamicRef":"#n"}}""")), null),
            unused("a reference as an enum value", ok(json("""{"enum":[$external]}""")), null),
            unused(
                "a discriminator as a constant",
                ok(json("""{"const":{"discriminator":{"propertyName":"k"}}}""")),
                null,
            ),
            unused("a reference in an extension", ok(json("""{"x-a":$external}""")), null),
            unused("a reference in an extension of the responses", """{"get":{"responses":{"x-a":$external}}}""", null),
            unused(
                "references as the values of a link",
                ok("""{"links":{"default":{"parameters":{"p":$external},"requestBody":$external}}}"""),
                null,
            ),
        )

    private val names =
        listOf("example", "examples", "default", "enum", "const").map {
            unused(
                "a reference of a property called $it",
                ok(json("""{"properties":{"$it":$external}}""")),
                "$media/schema/properties/$it/${'$'}ref",
            )
        } +
            listOf(
                unused(
                    "a reference of a schema called default",
                    "{}",
                    "/components/schemas/default/${'$'}ref",
                    ""","default":$external""",
                ),
                Row(
                    "a reference of a security scheme called default",
                    "{}",
                    """"securitySchemes":{"default":$external},"schemas":{"B":{$withX}}""",
                    """"securitySchemes":{"default":$external},"schemas":{"B":{}}""",
                    "/components/securitySchemes/default/${'$'}ref",
                ),
                unused(
                    "a reference of the default response",
                    """{"get":{"responses":{"default":$external}}}""",
                    "/paths/~1a/get/responses/default/${'$'}ref",
                ),
                Row(
                    "a reference of a response component called like an extension",
                    "{}",
                    """"responses":{"x-a":$external},"schemas":{"B":{$withX}}""",
                    """"responses":{"x-a":$external},"schemas":{"B":{}}""",
                    "/components/responses/x-a/${'$'}ref",
                ),
                unused(
                    "a reference of a callback expression called default",
                    """{"get":{"callbacks":{"c":{"default":$external}}}}""",
                    "/paths/~1a/get/callbacks/c/default/${'$'}ref",
                ),
                unused(
                    "a reference of a link",
                    ok("""{"links":{"l":$external}}"""),
                    "/paths/~1a/get/responses/200/links/l/${'$'}ref",
                ),
                Row(
                    "a reference behind a local one into an extension",
                    ok(json(ref("#/components/x-schemas/A"))),
                    """"x-schemas":{"A":{"items":$external}},"schemas":{"B":{$withX}}""",
                    """"x-schemas":{"A":{"items":$external}},"schemas":{"B":{}}""",
                    "/components/x-schemas/A/items/${'$'}ref",
                ),
                unused(
                    "a reference behind two local ones into a default",
                    ok(json(ref("#/components/schemas/A/default"))),
                    "/components/schemas/A/enum/0/items/${'$'}ref",
                    ""","A":{"default":${ref("#/components/schemas/A/enum/0")},"enum":[{"items":$external}]}""",
                ),
                unused("a local reference without a target", "{}", null, ""","A":{"items":${ref("#/nowhere")}}"""),
            )

    /** The [section] of the components loses `N`, which the [path] refers to by the document's own URI at [reference]. */
    private fun removedComponent(
        section: String,
        reference: String,
        path: (String) -> String,
    ) = Row(
        "a removed one of the $section",
        path(ref("https://h.invalid/api#/components/$section/N")),
        """"$section":{"N":{}}""",
        """"$section":{}""",
        "$reference/${'$'}ref",
    )

    private val otherComponents =
        listOf(
            removedComponent("pathItems", "/paths/~1a") { it },
            removedComponent("parameters", "/paths/~1a/get/parameters/0") { """{"get":{"parameters":[$it]}}""" },
            removedComponent("requestBodies", "/paths/~1a/get/requestBody") { """{"get":{"requestBody":$it}}""" },
            removedComponent("responses", "/paths/~1a/get/responses/200") { ok(it) },
            removedComponent("mediaTypes", "/paths/~1a/get/responses/200/content/a~1b") { ok("""{"content":{"a/b":$it}}""") },
            removedComponent("headers", "/paths/~1a/get/responses/200/headers/H") { ok("""{"headers":{"H":$it}}""") },
            removedComponent("callbacks", "/paths/~1a/get/callbacks/c") { """{"get":{"callbacks":{"c":$it}}}""" },
            removedComponent("x-schemas", "$media/schema") { ok(json(it)) },
            Row(
                "a removed security scheme that another one refers to",
                "{}",
                """"securitySchemes":{"A":${ref("https://h.invalid/api#/components/securitySchemes/B")},"B":{}}""",
                """"securitySchemes":{"A":${ref("https://h.invalid/api#/components/securitySchemes/B")}}""",
                "/components/securitySchemes/A/${'$'}ref",
            ),
            removedScheme("a pointer", "#/components/securitySchemes/N"),
            removedScheme("the document's own URI", "https://h.invalid/api#/components/securitySchemes/N"),
        )

    /** The security scheme `N` is removed, which an operation names by the [uri]. */
    private fun removedScheme(
        name: String,
        uri: String,
    ) = Row(
        "a removed security scheme named by $name",
        """{"get":{"security":[{"$uri":[]}]}}""",
        """"securitySchemes":{"N":{}}""",
        """"securitySchemes":{}""",
        "/paths/~1a/get/security",
    )

    @Test
    fun `a removed security scheme that the document names by a uri is breaking`() {
        val security = """"security":[{"#/components/securitySchemes/N":[]}]"""
        val baseline = Json.parseToJsonElement("""{$security,"components":{"securitySchemes":{"N":{}}}}""").jsonObject
        val current = Json.parseToJsonElement("""{$security}""").jsonObject

        val changes = OpenApiComparison(baseline, current).compare()

        assertEquals(listOf("/security"), changes.filter { it.severity == ChangeSeverity.BREAKING }.map { it.pointer })
    }

    @TestFactory
    fun `any change is breaking once a document holds a reference that is not followed`(): List<DynamicTest> =
        (schemas + otherComponents + unaffected + data + names).map { row ->
            dynamicTest(row.name) {
                val changes = OpenApiComparison(document(row.path, row.baseline), document(row.path, row.current)).compare()

                val unfollowed = changes.filter { it.severity == ChangeSeverity.BREAKING && "not followed" in it.message }
                assertEquals(listOfNotNull(row.reference), unfollowed.map { it.pointer })
            }
        }

    @TestFactory
    fun `a compatible change of a document that http4k rendered stays compatible`(): List<DynamicTest> =
        listOf("basic", "serializable")
            .flatMap { name -> listOf("3.0", "3.0.current", "3.1", "3.1.current").map { "contract-$name-$it" } }
            .map { name ->
                dynamicTest(name) {
                    val golden = checkNotNull(javaClass.getResource("/golden/$name.json")).readText()
                    val baseline = Json.parseToJsonElement(golden).jsonObject
                    val paths = baseline.getValue("paths").jsonObject + ("/added" to JsonObject(emptyMap()))

                    val changes = OpenApiComparison(baseline, JsonObject(baseline + ("paths" to JsonObject(paths)))).compare()

                    assertEquals(listOf("COMPATIBLE /paths/~1added"), changes.map { "${it.severity} ${it.pointer}" })
                }
            }
}
