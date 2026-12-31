package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/** A reference that is not followed must not hide a breaking change of the component it leads to. */
class UnfollowedReferenceTest {
    /**
     * The [path] item stays the same while the [baseline] components become the [current] ones; [expected] lists the
     * changes as `<B, C or N> <pointer>`.
     */
    private data class Row(
        val name: String,
        val path: String,
        val baseline: String,
        val current: String,
        val expected: List<String>,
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
    private val changed = listOf("B #/components/schemas/B/properties/x")

    /** Property `x` of schema `B` is removed, which has the [members] and which [schema] leads to. */
    private fun removedProperty(
        name: String,
        schema: String,
        members: String,
        others: String = "",
    ) = Row(
        name,
        ok(json(schema)),
        """"schemas":{"B":{$members,$withX}$others}""",
        """"schemas":{"B":{$members}$others}""",
        changed,
    )

    /** [removedProperty] where schema `A` with the id `https://h.invalid/a` refers to `b`, and `B` has the [id]. */
    private fun fromScope(id: String) =
        removedProperty(
            "a relative reference to the id $id",
            ref("#/components/schemas/A"),
            """"${'$'}id":"$id"""",
            ""","A":{"${'$'}id":"https://h.invalid/a","items":${ref("b")}}""",
        )

    private val schemas =
        listOf(
            removedProperty("a dot segment in a reference outside every id", ref("./b"), """"${'$'}id":"b""""),
            removedProperty(
                "a reference by the document's own URI",
                ref("https://h.invalid/api#/components/schemas/B"),
                """"type":"object"""",
            ),
            removedProperty("a dynamic reference", """{"${'$'}dynamicRef":"#n"}""", """"${'$'}dynamicAnchor":"n""""),
            removedProperty("a recursive reference", """{"${'$'}recursiveRef":"#"}""", """"${'$'}recursiveAnchor":true"""),
            removedProperty("a reference under an unknown keyword", """{"not":${ref("./b")}}""", """"${'$'}id":"b""""),
            removedProperty(
                "a dynamic reference under an unknown keyword",
                """{"not":{"${'$'}dynamicRef":"#n"}}""",
                """"${'$'}dynamicAnchor":"n"""",
            ),
            removedProperty(
                "a subtype that only its base leads to",
                """{"discriminator":{"propertyName":"kind"}}""",
                """"type":"object"""",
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
                listOf("B #/components/schemas/B/${'$'}defs"),
            ),
            Row(
                "a removed schema",
                ok(json(ref("./b"))),
                """"schemas":{"B":{"${'$'}id":"b"}}""",
                """"schemas":{}""",
                listOf("B #/components/schemas/B"),
            ),
            Row(
                "a change that only breaks a request",
                ok(json(ref("./b"))),
                """"schemas":{"B":{"${'$'}id":"b"}}""",
                """"schemas":{"B":{"${'$'}id":"b","minLength":1}}""",
                listOf("B #/components/schemas/B", "C #/components/schemas/B"),
            ),
        )

    private val unaffected =
        listOf(
            Row("unchanged schemas", ok(json(ref("./b"))), """"schemas":{"B":{$withX}}""", """"schemas":{"B":{$withX}}""", emptyList()),
            Row(
                "a changed description",
                ok(json(ref("./b"))),
                """"schemas":{"B":{"description":"a"}}""",
                """"schemas":{"B":{"description":"b"}}""",
                emptyList(),
            ),
            Row(
                "a changed schema nothing uses, without such a reference",
                ok(json("{}")),
                """"schemas":{"B":{$withX}}""",
                """"schemas":{"B":{}}""",
                emptyList(),
            ),
        )

    /** A followed reference leads to `B` as well, but not in a way that compares all of its change. */
    private val followedToo =
        listOf(
            Row(
                "a narrowed schema that a followed reference of a response leads to",
                ok(json("""{"properties":{"b":${ref("#/components/schemas/B")},"other":${ref("./b")}}}""")),
                """"schemas":{"B":{}}""",
                """"schemas":{"B":{"minLength":1}}""",
                listOf("B #/components/schemas/B", "C #/components/schemas/B"),
            ),
            // A refers to B before and to C now, D to C before and to B now, so B is only ever compared with C.
            Row(
                "a schema that followed references compare with others",
                ok(
                    json(
                        """{"properties":{"a":${ref("#/components/schemas/A")},"d":${ref("#/components/schemas/D")},
                            "other":${ref("./b")}}}""",
                    ),
                ),
                """"schemas":{"A":{"items":${ref("#/components/schemas/B")}},"B":{$withX},
                    "C":{},"D":{"items":${ref("#/components/schemas/C")}}}""",
                """"schemas":{"A":{"items":${ref("#/components/schemas/C")}},"B":{},
                    "C":{$withX},"D":{"items":${ref("#/components/schemas/B")}}}""",
                changed + "C #/components/schemas/C/properties/x",
            ),
            Row(
                "a removed schema that a followed reference led to",
                ok(json("""{"properties":{"a":${ref("#/components/schemas/A")},"other":${ref("./b")}}}""")),
                """"schemas":{"A":{"items":${ref("#/components/schemas/B")}},"B":{}}""",
                """"schemas":{"A":{"items":{}}}""",
                listOf("B #/components/schemas/B"),
            ),
            Row(
                "a response that followed references compare with others",
                """{"get":{"responses":{"200":${ref("#/components/responses/A")},"201":${ref("#/components/responses/D")},
                    "202":${ref("https://h.invalid/api#/components/responses/B")}}}}""",
                """"responses":{"A":${ref("#/components/responses/B")},"B":${json("{}")},
                    "C":{},"D":${ref("#/components/responses/C")}}""",
                """"responses":{"A":${ref("#/components/responses/C")},"B":{},
                    "C":${json("{}")},"D":${ref("#/components/responses/B")}}""",
                listOf(
                    "B /components/responses/B/content/application~1json",
                    "C /components/responses/C/content/application~1json",
                ),
            ),
        )

    private val own = "https://h.invalid/api#/components"

    private val otherComponents =
        listOf(
            Row(
                "a path item",
                ref("$own/pathItems/I"),
                """"pathItems":{"I":{"get":{}}}""",
                """"pathItems":{"I":{}}""",
                listOf("B /components/pathItems/I/get"),
            ),
            Row(
                "a parameter",
                """{"get":{"parameters":[${ref("$own/parameters/P")}]}}""",
                """"parameters":{"P":{"name":"p","in":"query"}}""",
                """"parameters":{"P":{"name":"q","in":"query"}}""",
                listOf("B /components/parameters/P", "C /components/parameters/P"),
            ),
            Row(
                "a request body",
                """{"post":{"requestBody":${ref("$own/requestBodies/R")}}}""",
                """"requestBodies":{"R":{"content":{}}}""",
                """"requestBodies":{"R":{"content":{},"required":true}}""",
                listOf("B /components/requestBodies/R/required"),
            ),
            Row(
                "a response",
                ok(ref("$own/responses/R")),
                """"responses":{"R":${json("{}")}}""",
                """"responses":{"R":{}}""",
                listOf("B /components/responses/R/content/application~1json"),
            ),
            Row(
                "a removed response",
                ok(ref("$own/responses/R")),
                """"responses":{"R":{}}""",
                """"responses":{}""",
                listOf("B /components/responses/R"),
            ),
            Row(
                "a media type",
                ok("""{"content":{"application/json":${ref("$own/mediaTypes/M")}}}"""),
                """"mediaTypes":{"M":{"schema":{$withX}}}""",
                """"mediaTypes":{"M":{"schema":{}}}""",
                listOf("B /components/mediaTypes/M/schema/properties/x"),
            ),
            Row(
                "a schema of an unchanged response",
                ok(ref("$own/responses/R")),
                """"responses":{"R":${json(ref("#/components/schemas/B"))}},"schemas":{"B":{$withX}}""",
                """"responses":{"R":${json(ref("#/components/schemas/B"))}},"schemas":{"B":{}}""",
                changed,
            ),
        )

    @TestFactory
    fun `a changed component is compared when a reference that is not followed may lead to it`(): List<DynamicTest> =
        (schemas + unaffected + followedToo + otherComponents).map { row ->
            dynamicTest(row.name) {
                val changes = OpenApiComparison(document(row.path, row.baseline), document(row.path, row.current)).compare()

                assertEquals(row.expected, changes.map { "${it.severity.name.first()} ${it.pointer}" })
            }
        }
}
