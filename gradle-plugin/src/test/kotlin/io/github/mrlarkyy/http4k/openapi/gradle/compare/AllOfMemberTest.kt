package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/** A member of an `allOf` applies like its keywords do beside the `allOf`, so losing it costs a client what losing those does. */
class AllOfMemberTest {
    /** A value for every keyword that the comparison knows, and for some that it does not. */
    private val values =
        mapOf(
            "type" to "\"object\"",
            "format" to "\"custom\"",
            "enum" to "[\"a\"]",
            "const" to "\"a\"",
            "minimum" to "1",
            "maximum" to "5",
            "exclusiveMinimum" to "1",
            "exclusiveMaximum" to "5",
            "minLength" to "1",
            "maxLength" to "5",
            "minItems" to "1",
            "maxItems" to "5",
            "minProperties" to "1",
            "maxProperties" to "5",
            "pattern" to "\"a\"",
            "multipleOf" to "3",
            "uniqueItems" to "true",
            "properties" to """{"a":{"type":"string"}}""",
            "required" to "[\"a\"]",
            "items" to """{"type":"string"}""",
            "additionalProperties" to """{"type":"string"}""",
            "oneOf" to """[{"type":"string"},{"type":"integer"}]""",
            "anyOf" to """[{"type":"string"},{"type":"integer"}]""",
            "allOf" to """[{"type":"string"},{"maxLength":5}]""",
            "discriminator" to """{"propertyName":"kind"}""",
            "not" to """{"type":"string"}""",
            "if" to """{"type":"string"}""",
            "prefixItems" to """[{"type":"string"}]""",
            "unevaluatedProperties" to "false",
            "nullable" to "true",
            "readOnly" to "true",
            "writeOnly" to "true",
            "contentEncoding" to "\"base64\"",
            "contentMediaType" to "\"image/png\"",
            "xml" to """{"name":"x"}""",
            "title" to "\"a\"",
            "description" to "\"a\"",
            "default" to "\"a\"",
            "example" to "\"a\"",
            "examples" to "[\"a\"]",
            "deprecated" to "true",
            "externalDocs" to """{"url":"https://a.invalid"}""",
            "\$ref" to "\"https://schemas.invalid/a.json\"",
            "\$id" to "\"https://schemas.invalid/b.json\"",
            "\$schema" to "\"https://schemas.invalid/c.json\"",
            "\$anchor" to "\"Here\"",
            "\$dynamicAnchor" to "\"Here\"",
            "\$comment" to "\"a\"",
            "\$defs" to """{"D":{"type":"string"}}""",
            "definitions" to """{"D":{"type":"string"}}""",
            "unknown" to "1",
        )

    /** What only restricts a value or says nothing of it, by the JSON Schema and OpenAPI specifications. */
    private val restricting =
        setOf(
            "type",
            "format",
            "enum",
            "const",
            "minimum",
            "maximum",
            "exclusiveMinimum",
            "exclusiveMaximum",
            "minLength",
            "maxLength",
            "minItems",
            "maxItems",
            "minProperties",
            "maxProperties",
            "required",
            "items",
            "additionalProperties",
            "allOf",
            "title",
            "description",
            "default",
            "example",
            "examples",
            "deprecated",
            "externalDocs",
            "\$anchor",
            "\$comment",
        )

    private fun ref(name: String): String = """{"${'$'}ref":"#/components/schemas/$name"}"""

    /** The ways to write a member that holds the schema `M`, whose text is given. */
    private val members =
        mapOf<String, (String) -> String>(
            "inline" to { it },
            "through a reference" to { ref("M") },
            "through two references" to { ref("Alias") },
            "in an allOf of its own" to { """{"allOf":[{"maxItems":7},${ref("M")}]}""" },
            "in the items" to { """{"items":$it}""" },
            "in the items through a reference" to { """{"items":${ref("M")}}""" },
        )

    private val others =
        mapOf(
            "one reference" to listOf(ref("P")),
            "one inline member" to listOf("""{"maxProperties":9}"""),
            "several members" to listOf(ref("P"), """{"maxProperties":9}""", """{"minItems":2}"""),
        )

    private fun breaks(
        baseline: String,
        current: String,
        direction: Direction,
        member: String,
    ): Boolean {
        val schemas = """{"M":$member,"Alias":${ref("M")},"P":{"minProperties":1}}"""
        val document = Json.parseToJsonElement("""{"openapi":"3.1.0","components":{"schemas":$schemas}}""") as JsonObject
        return SchemaComparison(document, document)
            .compare(Json.parseToJsonElement(baseline), Json.parseToJsonElement(current), direction, "#/s")
            .listed
            .any { it.severity == ChangeSeverity.BREAKING }
    }

    /** The keywords that can be dropped from a request, or added to a response, by changing [with] them to [without]. */
    private fun passing(
        direction: Direction,
        with: (String) -> String,
        without: String,
    ): List<String> =
        values.keys.filter { keyword ->
            val member = """{"$keyword":${values.getValue(keyword)}}"""
            when (direction) {
                Direction.REQUEST -> !breaks(with(member), without, direction, member)
                Direction.RESPONSE -> !breaks(without, with(member), direction, member)
            }
        }

    private fun perDirection(check: (Direction) -> Unit): List<DynamicTest> =
        listOf(Direction.REQUEST to "dropped from a request", Direction.RESPONSE to "added to a response").map { (direction, name) ->
            dynamicTest(name) { check(direction) }
        }

    @TestFactory
    fun `only a keyword that restricts a value passes in place`(): List<DynamicTest> =
        perDirection { direction ->
            val inPlace = passing(direction, { it }, "{}")

            // An added property restricts a value and is reported as such, a client only loses one that is removed.
            val added = if (direction == Direction.RESPONSE) setOf("properties") else emptySet()
            assertEquals((restricting + added).sorted(), inPlace.sorted())
        }

    @TestFactory
    fun `an allOf member passes when its keywords do in place`(): List<DynamicTest> =
        perDirection { direction ->
            val differences =
                members.flatMap { (way, member) ->
                    val inPlace = passing(direction, member, "{}")
                    others.flatMap { (left, rest) ->
                        val whole = rest.joinToString(",", """{"allOf":[""", "]}")
                        val asMember = passing(direction, { (rest + member(it)).joinToString(",", """{"allOf":[""", "]}") }, whole)
                        (asMember - inPlace.toSet()).map { "$it $way passes beside $left" } +
                            (inPlace - asMember.toSet()).map { "$it $way breaks beside $left" }
                    }
                }

            assertEquals(emptyList(), differences)
        }

    @TestFactory
    fun `a member that reaches its last schema on countless ways is judged by it`(): List<DynamicTest> =
        listOf(Triple("a limit", """{"maxLength":5}""", "COMPATIBLE"), Triple("a name in XML", """{"xml":{"name":"x"}}""", "BREAKING"))
            .map { (name, last, expected) ->
                dynamicTest(name) {
                    val levels =
                        (0 until 60).joinToString(",") {
                            val next = ref("L${it + 1}")
                            """"L$it":{"items":$next,"additionalProperties":$next}"""
                        }
                    val document = Json.parseToJsonElement("""{"openapi":"3.1.0","components":{"schemas":{$levels,"L60":$last}}}""")
                    val baseline = Json.parseToJsonElement("""{"allOf":[{"maxProperties":9},${ref("L0")}]}""")
                    val current = Json.parseToJsonElement("""{"allOf":[{"maxProperties":9}]}""")

                    val changes =
                        SchemaComparison(document as JsonObject, document).compare(baseline, current, Direction.REQUEST, "#/s").listed

                    assertEquals(listOf("$expected #/s/allOf/1"), changes.map { "${it.severity} ${it.pointer}" })
                }
            }

    @Test
    fun `every keyword that the comparison names is among those tested`() {
        assertEquals(emptySet(), SchemaShape.INDEPENDENT + SchemaShape.ANNOTATIONS - values.keys)
    }
}
