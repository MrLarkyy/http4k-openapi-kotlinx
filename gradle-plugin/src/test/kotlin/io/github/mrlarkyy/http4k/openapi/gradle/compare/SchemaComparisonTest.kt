package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SchemaComparisonTest {
    /** [request] and [response] list the expected changes as `<B or C> <pointer below the compared schema>`. */
    private data class Row(
        val name: String,
        val baseline: String,
        val current: String,
        val request: List<String>,
        val response: List<String>,
        val baselineSchemas: String = "{}",
        val currentSchemas: String = baselineSchemas,
        val baselineVersion: String = "3.1.0",
        val currentVersion: String = "3.1.0",
    )

    private data class Unfollowable(
        val name: String,
        val ref: String,
        val schemas: String,
        val reason: String,
    )

    private val narrowed = listOf("B") to listOf("C")
    private val widened = listOf("C") to listOf("B")
    private val broken = listOf("B") to listOf("B")
    private val same = emptyList<String>() to emptyList<String>()

    private fun row(
        name: String,
        baseline: String,
        current: String,
        expected: Pair<List<String>, List<String>>,
        at: String = "",
    ): Row =
        Row(
            name,
            baseline,
            current,
            expected.first.map { "$it s$at" },
            expected.second.map { "$it s$at" },
        )

    private val keywords =
        listOf(
            row("a type narrowed to integer", """{"type":"number"}""", """{"type":"integer"}""", narrowed, "/type"),
            row("a type widened to number", """{"type":"integer"}""", """{"type":"number"}""", widened, "/type"),
            row("another type", """{"type":"string"}""", """{"type":"boolean"}""", broken, "/type"),
            row("a removed type", """{"type":"string"}""", "{}", widened, "/type"),
            row("narrower items", """{"items":{"type":"number"}}""", """{"items":{"type":"integer"}}""", narrowed, "/items/type"),
            row("removed items", """{"items":{"type":"string"}}""", "{}", widened, "/items/type"),
            row(
                "forbidden additional properties",
                "{}",
                """{"additionalProperties":false}""",
                narrowed,
                "/additionalProperties",
            ),
            row(
                "wider additional properties",
                """{"additionalProperties":{"type":"integer"}}""",
                """{"additionalProperties":{"type":"number"}}""",
                widened,
                "/additionalProperties/type",
            ),
            row("a raised minimum", """{"minimum":1}""", """{"minimum":2}""", narrowed),
            row("a raised maximum", """{"maximum":1}""", """{"maximum":2}""", widened),
            row("a minimum made exclusive", """{"minimum":1}""", """{"exclusiveMinimum":1}""", narrowed),
            row("an added length limit", "{}", """{"maxLength":5}""", narrowed),
            row("a lowered item minimum", """{"minItems":2}""", """{"minItems":1}""", widened),
            row("int64 narrowed to int32", """{"format":"int64"}""", """{"format":"int32"}""", narrowed, "/format"),
            row("float widened to double", """{"format":"float"}""", """{"format":"double"}""", widened, "/format"),
            row("another format", """{"format":"date"}""", """{"format":"uuid"}""", broken, "/format"),
            row("a removed enum value", """{"enum":["a","b"]}""", """{"enum":["a"]}""", broken, "/enum"),
            row("an added enum value", """{"enum":["a"]}""", """{"enum":["a","b"]}""", widened, "/enum"),
            row("an added enum", "{}", """{"enum":["a"]}""", narrowed, "/enum"),
            row("enum numbers written differently", """{"enum":[1,100,0]}""", """{"enum":[1.0,1e2,-0.0]}""", same),
            row("a const number written differently", """{"const":1}""", """{"const":1.0}""", same),
            row("nested enum numbers written differently", """{"enum":[{"a":[1]}]}""", """{"enum":[{"a":[1.0]}]}""", same),
            row(
                "an enum number replaced by its text",
                """{"enum":[1]}""",
                """{"enum":["1"]}""",
                listOf("B", "C") to listOf("B", "B"),
                "/enum",
            ),
            row(
                "an enum number with a huge exponent",
                """{"enum":[1e-1000000000,1]}""",
                """{"enum":[1]}""",
                broken,
                "/enum",
            ),
            row("a removed property", """{"properties":{"a":{}}}""", """{"properties":{}}""", broken, "/properties/a"),
            row(
                "an added optional property",
                "{}",
                """{"properties":{"a/b":{}}}""",
                listOf("C") to listOf("C"),
                "/properties/a~1b",
            ),
            row(
                "an added required property",
                "{}",
                """{"properties":{"a":{}},"required":["a"]}""",
                listOf("B") to listOf("C"),
                "/properties/a",
            ),
            row(
                "a property made required",
                """{"properties":{"a":{}}}""",
                """{"properties":{"a":{}},"required":["a"]}""",
                narrowed,
                "/properties/a",
            ),
            row(
                "a property made optional",
                """{"properties":{"a":{}},"required":["a"]}""",
                """{"properties":{"a":{}}}""",
                widened,
                "/properties/a",
            ),
            Row(
                "a map replaced by named properties of another type",
                """{"additionalProperties":{"type":"string"}}""",
                """{"properties":{"a":{"type":"integer"}}}""",
                listOf("C s/properties/a", "B s/properties/a/type", "C s/additionalProperties/type"),
                listOf("C s/properties/a", "B s/properties/a/type", "B s/additionalProperties/type"),
            ),
            row(
                "a property added to a closed object",
                """{"additionalProperties":false}""",
                """{"additionalProperties":false,"properties":{"a":{}}}""",
                widened,
                "/properties/a",
            ),
            row(
                "a property added beside pattern properties",
                """{"patternProperties":{"^a":{"type":"string"}}}""",
                """{"patternProperties":{"^a":{"type":"string"}},"properties":{"a":{"type":"integer"}}}""",
                broken,
                "/properties/a",
            ),
            row(
                "an undeclared required property declared as optional",
                """{"required":["a"]}""",
                """{"properties":{"a":{}}}""",
                widened,
                "/properties/a",
            ),
            Row(
                "an undeclared required property declared as optional with a schema",
                """{"required":["a"]}""",
                """{"properties":{"a":{"type":"integer"}}}""",
                listOf("C s/properties/a", "B s/properties/a/type"),
                listOf("B s/properties/a", "C s/properties/a/type"),
            ),
            Row(
                "an undeclared required property declared with a schema",
                """{"required":["a"]}""",
                """{"properties":{"a":{"type":"integer"}},"required":["a"]}""",
                listOf("C s/properties/a", "B s/properties/a/type"),
                listOf("C s/properties/a", "C s/properties/a/type"),
            ),
            Row(
                "a property added where any additional property was allowed",
                """{"additionalProperties":true}""",
                """{"additionalProperties":true,"properties":{"a":{"type":"integer"}}}""",
                listOf("C s/properties/a", "B s/properties/a/type"),
                listOf("C s/properties/a", "C s/properties/a/type"),
            ),
            Row(
                "a property added to the values of a map where any additional property was allowed",
                """{"additionalProperties":{"additionalProperties":{}}}""",
                """{"additionalProperties":{"additionalProperties":{},"properties":{"a":{"type":"integer"}}}}""",
                listOf("C s/additionalProperties/properties/a", "B s/additionalProperties/properties/a/type"),
                listOf("C s/additionalProperties/properties/a", "C s/additionalProperties/properties/a/type"),
            ),
            row(
                "an added oneOf branch",
                """{"oneOf":[{"type":"string"},{"type":"boolean"}]}""",
                """{"oneOf":[{"type":"string"},{"type":"boolean"},{"type":"integer"}]}""",
                widened,
                "/oneOf/2",
            ),
            row(
                "an added oneOf branch that overlaps another",
                """{"oneOf":[{"type":"string"},{"type":"integer"}]}""",
                """{"oneOf":[{"type":"string"},{"type":"integer"},{"type":"number"}]}""",
                broken,
                "/oneOf/2",
            ),
            row(
                "a removed oneOf branch that overlapped another",
                """{"oneOf":[{"type":"string"},{"type":"boolean"},{"enum":["a"]}]}""",
                """{"oneOf":[{"type":"string"},{"type":"boolean"}]}""",
                broken,
                "/oneOf/2",
            ),
            row(
                "an added oneOf branch told apart by a constant",
                """{"oneOf":[{"type":"object","properties":{"k":{"const":"a"}},"required":["k"]},{"type":"string"}]}""",
                """{"oneOf":[{"type":"object","properties":{"k":{"const":"a"}},"required":["k"]},{"type":"string"},
                    {"type":"object","properties":{"k":{"const":"b"}},"required":["k"]}]}""",
                widened,
                "/oneOf/2",
            ),
            row(
                "a removed anyOf branch",
                """{"anyOf":[{"type":"string"},{"type":"boolean"}, {"type":"integer"}]}""",
                """{"anyOf":[{"type":"integer"},{"type":"string"}]}""",
                narrowed,
                "/anyOf/1",
            ),
            row(
                "an added allOf branch",
                """{"allOf":[{"type":"object"},{"maxProperties":3}]}""",
                """{"allOf":[{"type":"object"},{"maxProperties":3},{"minProperties":1}]}""",
                narrowed,
                "/allOf/2",
            ),
            row("an unknown keyword", """{"pattern":"a"}""", """{"pattern":"b"}""", broken, "/pattern"),
            row(
                "another xml name",
                """{"properties":{"id":{"xml":{"name":"id"}}}}""",
                """{"properties":{"id":{"xml":{"name":"ident"}}}}""",
                broken,
                "/properties/id/xml",
            ),
            row(
                "null dropped from an enum beside a type that keeps it",
                """{"type":["string","null"],"enum":["a",null]}""",
                """{"type":["string","null"],"enum":["a"]}""",
                narrowed,
            ),
            row(
                "null dropped from a type beside a union that keeps it",
                """{"type":["object","null"],"anyOf":[{"type":"object"},{"type":"null"}]}""",
                """{"type":"object","anyOf":[{"type":"object"},{"type":"null"}]}""",
                narrowed,
            ),
            row(
                "a null branch dropped from a union beside a type that keeps null",
                """{"type":["object","null"],"anyOf":[{"type":"object"},{"type":"null"}]}""",
                """{"type":["object","null"],"anyOf":[{"type":"object"}]}""",
                narrowed,
            ),
            row(
                "changed annotations",
                """{"description":"a","title":"a","example":1,"default":1,"x-a":1}""",
                """{"description":"b","title":"b","example":2,"default":2,"x-a":2}""",
                same,
            ),
        )

    /** A property without a schema that got one for null alone. */
    private fun nullOnly(
        written: String,
        keyword: String,
    ): Row =
        row(
            "a property restricted to null by $written",
            """{"properties":{"a":{}}}""",
            """{"properties":{"a":$written}}""",
            narrowed,
            "/properties/a/$keyword",
        )

    private val nullsAlone =
        listOf(
            nullOnly("""{"type":"null"}""", "type"),
            nullOnly("""{"const":null}""", "const"),
            nullOnly("""{"enum":[null]}""", "enum"),
            nullOnly("""{"type":"null","enum":[null]}""", "type"),
            row("a const of null given up", """{"const":null}""", "{}", widened, "/const"),
            Row(
                "a const of null behind a reference",
                "{}",
                """{${ref("N")}}""",
                listOf("B s/const"),
                listOf("C s/const"),
                """{"N":{"const":null}}""",
            ),
            Row(
                "a const of null behind a reference with a keyword beside it",
                """{"maxLength":1}""",
                """{${ref("N")},"maxLength":1}""",
                listOf("B s/const"),
                listOf("C s/const"),
                """{"N":{"const":null}}""",
            ),
            Row(
                "an enum of one text replaced by one of null",
                """{"enum":[""]}""",
                """{"enum":[null]}""",
                listOf("C s", "B s/enum", "C s/enum"),
                listOf("B s", "C s/enum", "B s/enum"),
            ),
        )

    private val versions =
        listOf(
            row("nullable in 3.0 and 3.1", """{"type":"string","nullable":true}""", """{"type":["string","null"]}""", same)
                .copy(baselineVersion = "3.0.3"),
            row(
                "a nullable enum in 3.0 and 3.1",
                """{"type":"string","nullable":true,"enum":["a"]}""",
                """{"type":["string","null"],"enum":["a",null]}""",
                same,
            ).copy(baselineVersion = "3.0.3"),
            row(
                "exclusive bounds in 3.0 and 3.1",
                """{"minimum":1,"exclusiveMinimum":true,"maximum":9,"exclusiveMaximum":false}""",
                """{"exclusiveMinimum":1,"maximum":9.0}""",
                same,
            ).copy(baselineVersion = "3.0.3"),
            row(
                "a listed null dropped from a nullable 3.0 enum",
                """{"type":"string","nullable":true,"enum":["a",null]}""",
                """{"type":"string","nullable":true,"enum":["a"]}""",
                narrowed,
            ).copy(baselineVersion = "3.0.3", currentVersion = "3.0.3"),
            Row(
                "nullable kept when moving to 3.1",
                """{"type":"string","nullable":true}""",
                """{"type":"string","nullable":true}""",
                listOf("B s", "B s/nullable"),
                listOf("C s", "B s/nullable"),
                baselineVersion = "3.0.3",
            ),
            Row(
                "a boolean exclusive bound kept when moving to 3.1",
                """{"minimum":1,"exclusiveMinimum":true}""",
                """{"minimum":1,"exclusiveMinimum":true}""",
                listOf("C s", "B s/exclusiveMinimum"),
                listOf("B s", "B s/exclusiveMinimum"),
                baselineVersion = "3.0.3",
            ),
            Row(
                "a keyword next to a reference, ignored until 3.1",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":3}""",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":3}""",
                listOf("B s", "B s/maxLength"),
                listOf("C s", "B s/maxLength"),
                """{"A":{"type":"string"}}""",
                baselineVersion = "3.0.3",
            ),
            Row(
                "an inline limit replaced by one that 3.0 ignores next to a reference",
                """{"type":"string","maxLength":9}""",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":9}""",
                listOf("B s", "B s/maxLength"),
                listOf("C s", "B s/maxLength"),
                """{"A":{"type":"string","maxLength":3}}""",
                baselineVersion = "3.0.3",
                currentVersion = "3.0.3",
            ),
            row("a type that became nullable", """{"type":"string"}""", """{"type":["string","null"]}""", widened),
            row("a const and an enum of one value", """{"const":"a"}""", """{"enum":["a"]}""", same),
            row("a null const and the null type", """{"const":null}""", """{"type":"null"}""", same),
            Row(
                "a null branch in 3.0 and 3.1",
                """{"anyOf":[{"${'$'}ref":"#/components/schemas/A"},{"type":"object","nullable":true,"enum":[null]}]}""",
                """{"anyOf":[{"${'$'}ref":"#/components/schemas/A"},{"type":"null"}]}""",
                emptyList(),
                emptyList(),
                """{"A":{"type":"object"}}""",
                baselineVersion = "3.0.3",
            ),
            Row(
                "a reference that became nullable in 3.0",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{"anyOf":[{"${'$'}ref":"#/components/schemas/A"},{"type":"object","nullable":true,"enum":[null]}]}""",
                listOf("C s"),
                listOf("B s"),
                """{"A":{"type":"object"}}""",
                baselineVersion = "3.0.3",
                currentVersion = "3.0.3",
            ),
            row(
                "null dropped from an external reference",
                """{"nullable":true,"allOf":[{"${'$'}ref":"https://schemas.invalid/a.json"}]}""",
                """{"${'$'}ref":"https://schemas.invalid/a.json"}""",
                narrowed,
            ).copy(baselineVersion = "3.0.3", currentVersion = "3.0.3"),
            Row(
                "a nullable reference in 3.0 and 3.1",
                """{"nullable":true,"allOf":[{"${'$'}ref":"#/components/schemas/A"}]}""",
                """{"oneOf":[{"${'$'}ref":"#/components/schemas/A"},{"type":"null"}]}""",
                emptyList(),
                emptyList(),
                """{"A":{"type":"object"}}""",
                baselineVersion = "3.0.3",
            ),
        )

    private val references =
        listOf(
            Row(
                "a change in a recursive schema, reported once",
                """{"properties":{"a":{"${'$'}ref":"#/components/schemas/A"},"b":{"${'$'}ref":"#/components/schemas/A"}}}""",
                """{"properties":{"a":{"${'$'}ref":"#/components/schemas/A"},"b":{"${'$'}ref":"#/components/schemas/A"}}}""",
                listOf("B components/schemas/A/properties/id/type"),
                listOf("C components/schemas/A/properties/id/type"),
                """{"A":{"properties":{"id":{"type":"number"},"next":{"${'$'}ref":"#/components/schemas/A"}}}}""",
                """{"A":{"properties":{"id":{"type":"integer"},"next":{"${'$'}ref":"#/components/schemas/A"}}}}""",
            ),
            Row(
                "a reference replaced by the same schema inline",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{"type":"string"}""",
                emptyList(),
                emptyList(),
                """{"A":{"${'$'}ref":"#/components/schemas/B"},"B":{"type":"string"}}""",
            ),
            Row(
                "a removed recursive schema, followed once",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{}""",
                listOf("C s/type"),
                listOf("B s/type"),
                """{"A":{"type":"array","items":{"${'$'}ref":"#/components/schemas/A"}}}""",
            ),
            Row(
                "a recursive map replaced by any object",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{"type":"object"}""",
                listOf("C s/additionalProperties/type"),
                listOf("B s/additionalProperties/type"),
                """{"A":{"type":"object","additionalProperties":{"${'$'}ref":"#/components/schemas/A"}}}""",
            ),
            Row(
                "a percent-encoded reference",
                """{"${'$'}ref":"#/components/schemas/%7Bid%7D"}""",
                """{"type":"string"}""",
                emptyList(),
                emptyList(),
                """{"{id}":{"type":"string"}}""",
            ),
            Row(
                "a keyword added next to a reference",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":3}""",
                listOf("B s"),
                listOf("C s"),
                """{"A":{"type":"string"}}""",
            ),
            Row(
                "a limit looser than the referenced one added beside a new reference",
                """{"type":"string","maxLength":9}""",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":9}""",
                listOf("B s/maxLength"),
                listOf("B s/maxLength"),
                """{"A":{"type":"string","maxLength":3}}""",
            ),
            Row(
                "other types beside a new reference",
                """{"type":["string","integer"]}""",
                """{"${'$'}ref":"#/components/schemas/A","type":["string","integer"]}""",
                listOf("B s/type"),
                listOf("B s/type"),
                """{"A":{"type":"string"}}""",
            ),
            Row(
                "another property schema beside a new reference",
                """{"type":"object","properties":{"id":{"type":"string"}}}""",
                """{"${'$'}ref":"#/components/schemas/A","properties":{"id":{"type":"string"}}}""",
                listOf("B s/properties"),
                listOf("B s/properties"),
                """{"A":{"type":"object","properties":{"id":{"type":"integer"}}}}""",
            ),
            Row(
                "a reference with a tighter limit replaced by the limit inline",
                """{"${'$'}ref":"#/components/schemas/A","maxLength":3}""",
                """{"type":"string","maxLength":3}""",
                listOf("B s/maxLength"),
                listOf("B s/maxLength"),
                """{"A":{"type":"string","maxLength":9}}""",
            ),
            Row(
                "closed additional properties beside a reference with properties",
                """{"type":"object","properties":{"id":{}},"additionalProperties":false}""",
                """{"${'$'}ref":"#/components/schemas/A","additionalProperties":false}""",
                listOf("B s/additionalProperties"),
                listOf("B s/additionalProperties"),
                """{"A":{"type":"object","properties":{"id":{}}}}""",
            ),
            Row(
                "a change behind an unknown keyword",
                """{"not":{"${'$'}ref":"#/components/schemas/A"}}""",
                """{"not":{"${'$'}ref":"#/components/schemas/A"}}""",
                listOf("B components/schemas/A/type"),
                listOf("B components/schemas/A/type"),
                """{"A":{"type":"number"}}""",
                """{"A":{"type":"integer"}}""",
            ),
            Row(
                "a property added behind an unknown keyword",
                """{"not":{"${'$'}ref":"#/components/schemas/A"}}""",
                """{"not":{"${'$'}ref":"#/components/schemas/A"}}""",
                listOf("B components/schemas/A/properties/b"),
                listOf("B components/schemas/A/properties/b"),
                """{"A":{"properties":{"a":{}}}}""",
                """{"A":{"properties":{"a":{},"b":{}}}}""",
            ),
            Row(
                "an added oneOf branch told apart by a discriminator",
                """{"oneOf":[{"${'$'}ref":"#/components/schemas/A"},{"${'$'}ref":"#/components/schemas/B"}],
                    "discriminator":{"propertyName":"t","mapping":{}}}""",
                """{"oneOf":[{"${'$'}ref":"#/components/schemas/A"},{"${'$'}ref":"#/components/schemas/B"},
                    {"${'$'}ref":"#/components/schemas/C"}],"discriminator":{"propertyName":"t","mapping":{}}}""",
                listOf("C s/oneOf/2"),
                listOf("B s/oneOf/2"),
                """{"A":{},"B":{},"C":{}}""",
            ),
            Row(
                "a removed subtype with its discriminator value",
                """{"oneOf":[{"${'$'}ref":"#/components/schemas/A"},{"${'$'}ref":"#/components/schemas/B"}],
                    "discriminator":{"propertyName":"t","mapping":{"a":"#/A","b":"#/B"}}}""",
                """{"oneOf":[{"${'$'}ref":"#/components/schemas/A"},{"${'$'}ref":"#/components/schemas/C"}],
                    "discriminator":{"propertyName":"t","mapping":{"a":"#/A"}}}""",
                listOf("C s/oneOf/1", "B s/oneOf/1", "B s/discriminator/mapping/b"),
                listOf("B s/oneOf/1", "C s/oneOf/1", "C s/discriminator/mapping/b"),
                """{"A":{},"B":{},"C":{}}""",
            ),
            Row(
                "another default subtype",
                """{"discriminator":{"propertyName":"t","mapping":{"a":"A","b":"B"},"defaultMapping":"A"}}""",
                """{"discriminator":{"propertyName":"t","mapping":{"a":"A","b":"B"},"defaultMapping":"B"}}""",
                listOf("B s/discriminator"),
                listOf("B s/discriminator"),
            ),
            Row(
                "a removed default subtype",
                """{"discriminator":{"propertyName":"t","mapping":{"a":"A"},"defaultMapping":"A"}}""",
                """{"discriminator":{"propertyName":"t","mapping":{"a":"A"}}}""",
                listOf("B s/discriminator"),
                listOf("B s/discriminator"),
            ),
            Row(
                "a changed target of an anchor reference",
                """{"${'$'}ref":"#Address"}""",
                """{"${'$'}ref":"#Address"}""",
                listOf("B #Address/type"),
                listOf("C #Address/type"),
                """{"A":{"${'$'}anchor":"Address","type":"number"}}""",
                """{"A":{"${'$'}anchor":"Address","type":"integer"}}""",
            ),
            Row(
                "a changed target of a reference to a schema with both anchor keywords",
                """{"${'$'}ref":"#Address"}""",
                """{"${'$'}ref":"#Address"}""",
                listOf("B #Address/type"),
                listOf("C #Address/type"),
                """{"A":{"${'$'}anchor":"Address","${'$'}dynamicAnchor":"Address","type":"number"}}""",
                """{"A":{"${'$'}anchor":"Address","${'$'}dynamicAnchor":"Address","type":"integer"}}""",
            ),
            Row(
                "a changed target of a reference to a dynamic anchor alone",
                """{"${'$'}ref":"#Address"}""",
                """{"${'$'}ref":"#Address"}""",
                listOf("B #Address/type"),
                listOf("C #Address/type"),
                """{"A":{"${'$'}dynamicAnchor":"Address","type":"number"}}""",
                """{"A":{"${'$'}dynamicAnchor":"Address","type":"integer"}}""",
            ),
            Row(
                "an anchor repeated in data beside its schema",
                """{"${'$'}ref":"#Address"}""",
                """{"${'$'}ref":"#Address"}""",
                listOf("B #Address/type"),
                listOf("C #Address/type"),
                """{"A":{"${'$'}anchor":"Address","type":"number","default":{"${'$'}anchor":"Address"},
                    "x-a":{"${'$'}anchor":"Address"}}}""",
                """{"A":{"${'$'}anchor":"Address","type":"integer","default":{"${'$'}anchor":"Address"},
                    "x-a":{"${'$'}anchor":"Address"}}}""",
            ),
            Row(
                "an anchor under a property named default",
                """{"${'$'}ref":"#Id"}""",
                """{"${'$'}ref":"#Id"}""",
                listOf("B #Id/type"),
                listOf("C #Id/type"),
                """{"A":{"properties":{"default":{"${'$'}anchor":"Id","type":"number"}}}}""",
                """{"A":{"properties":{"default":{"${'$'}anchor":"Id","type":"integer"}}}}""",
            ),
            Row(
                "an unchanged recursive anchor",
                """{"${'$'}ref":"#Node"}""",
                """{"${'$'}ref":"#Node"}""",
                emptyList(),
                emptyList(),
                """{"A":{"${'$'}anchor":"Node","type":"object","properties":{"next":{"${'$'}ref":"#Node"}}}}""",
            ),
            Row(
                "an anchor added to a schema",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                """{"${'$'}ref":"#/components/schemas/A"}""",
                emptyList(),
                emptyList(),
                """{"A":{"type":"string"}}""",
                """{"A":{"${'$'}anchor":"Name","type":"string"}}""",
            ),
            row(
                "an unchanged external reference",
                """{"${'$'}ref":"https://schemas.invalid/a.json"}""",
                """{"${'$'}ref":"https://schemas.invalid/a.json"}""",
                same,
            ),
            row(
                "another external reference",
                """{"${'$'}ref":"https://schemas.invalid/a.json"}""",
                """{"${'$'}ref":"https://schemas.invalid/b.json"}""",
                broken,
            ),
        )

    private fun ref(name: String): String = """"${'$'}ref":"#/components/schemas/$name""""

    private fun orNull(schema: String): String = """{"anyOf":[$schema,{"type":"null"}]}"""

    private fun strings(vararg names: String): String = names.joinToString(",", """"properties":{""", "}") { """"$it":{"type":"string"}""" }

    /** `N` and `M` accept null, `A` and `B` do not. */
    private val nullable =
        """{"N":{"type":["object","null"]},"M":{"type":["object","null"]},"S":{"type":["string","null"]},
            "A":{"type":"object"},"B":{"type":"object","minProperties":1}}"""

    /**
     * `A` and `B` refer to each other. A null branch is put beside the one named [wrapped], after the [first] one was
     * looked at, and [type] is the last thing that the two accept.
     */
    private fun cycle(
        name: String,
        first: String,
        wrapped: String,
        type: String,
        expected: Pair<List<String>, List<String>>,
    ): Row {
        val schemas =
            """{"A":{"anyOf":[{${ref("B")}},{"type":"string"}]},"B":{"anyOf":[{${ref("A")}},{"type":"$type","maxLength":3}]}}"""
        return row(
            name,
            """{"properties":{"x":{${ref(first)}},"y":{${ref(wrapped)}}}}""",
            """{"properties":{"x":{${ref(first)}},"y":{"oneOf":[{${ref(wrapped)}},{"type":"null"}]}}}""",
            expected,
            "/properties/y",
        ).copy(baselineSchemas = schemas, currentSchemas = schemas)
    }

    private val nulls =
        listOf(
            row(
                "null dropped from a type beside references that keep it",
                """{"type":["object","null"],"anyOf":[{${ref("N")}},{${ref("M")}}]}""",
                """{"type":"object","anyOf":[{${ref("N")}},{${ref("M")}}]}""",
                narrowed,
            ),
            row(
                "null added to an allOf",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                orNull("""{"allOf":[{${ref("A")}},{${ref("B")}}]}"""),
                widened,
            ),
            row("null added to a lone enum", """{"enum":["a"]}""", orNull("""{"enum":["a"]}"""), widened),
            row("null added to a lone const", """{"const":"a"}""", orNull("""{"const":"a"}"""), widened),
            row("null added to a not", """{"not":{"type":"integer"}}""", orNull("""{"not":{"type":"integer"}}"""), broken),
            row(
                "null added to an enum whose reference accepts it",
                """{${ref("S")},"enum":["a"]}""",
                """{"type":["string","null"],"enum":["a",null]}""",
                widened,
            ),
            Row(
                "null dropped from an enum together with its type",
                """{"type":["string","null"],"enum":["a",null]}""",
                """{"enum":["a"]}""",
                listOf("B s", "C s/type"),
                listOf("C s", "B s/type"),
            ),
            row(
                "a null branch added to a oneOf whose other branch accepts null",
                """{${ref("N")}}""",
                """{"oneOf":[{${ref("N")}},{"type":"null"}]}""",
                narrowed,
            ),
            row(
                "a null branch added to a oneOf whose other branch accepts anything",
                """{"maxLength":2}""",
                """{"oneOf":[{"maxLength":2},{"type":"null"}]}""",
                narrowed,
            ),
            row(
                "a null branch added around a oneOf that has one",
                """{"oneOf":[{"type":"null"},{${ref("A")}}]}""",
                """{"oneOf":[{"type":"null"},{"oneOf":[{"type":"null"},{${ref("A")}}]}]}""",
                narrowed,
            ),
            // The union of null and one schema means that schema or null, but with null twice it stays a union.
            Row(
                "a second null branch in a oneOf with one other branch",
                """{"oneOf":[{"type":"null"},{${ref("A")}}]}""",
                """{"oneOf":[{"type":"null"},{"type":"null"},{${ref("A")}}]}""",
                listOf("B s", "B s"),
                listOf("C s", "B s"),
            ),
            row(
                "null in one more branch beside a schema with a keyword that may reject it",
                """{"type":["string","null"],"not":{"type":"integer"}}""",
                """{"oneOf":[{"type":"null"},{"type":["string","null"],"not":{"type":"integer"}}]}""",
                broken,
            ),
            Row(
                "a second null branch in a oneOf",
                """{"oneOf":[{"type":"null"},{"type":"string"},{"type":"integer"}]}""",
                """{"oneOf":[{"type":"null"},{"type":"null"},{"type":"string"},{"type":"integer"}]}""",
                listOf("B s"),
                listOf("C s"),
            ),
            Row(
                "a schema beside the null branch of a oneOf that got a null branch itself",
                """{"oneOf":[{"type":"null"},{${ref("A")}}]}""",
                """{"oneOf":[{"type":"null"},{${ref("A")}}]}""",
                listOf("B s", "C components/schemas/A"),
                listOf("C s", "B components/schemas/A"),
                """{"A":{"type":"string"}}""",
                """{"A":{"oneOf":[{"type":"null"},{"type":"string"}]}}""",
            ),
            row(
                "null added beside a keyword that may reject it",
                """{"type":["string","null"],"not":{"type":"integer"}}""",
                orNull("""{"type":["string","null"],"not":{"type":"integer"}}"""),
                broken,
            ),
            cycle("null added to a cycle of unions, looked at from its first schema", "A", "B", "integer", widened),
            cycle("null added to a cycle of unions, looked at from its second schema", "B", "A", "integer", widened),
            cycle("null repeated for a cycle of unions, looked at from its first schema", "A", "B", "null", narrowed),
            cycle("null repeated for a cycle of unions, looked at from its second schema", "B", "A", "null", narrowed),
            Row(
                "a schema beside the null branch of a oneOf that became nullable",
                """{"oneOf":[{${ref("A")}},{"type":"null"}]}""",
                """{"oneOf":[{${ref("A")}},{"type":"null"}]}""",
                listOf("B s", "C components/schemas/A"),
                listOf("C s", "B components/schemas/A"),
                """{"A":{"type":"string"}}""",
                """{"A":{"type":["string","null"]}}""",
            ),
            Row(
                "a schema of two branches that became nullable, reported where it is",
                """{"anyOf":[{${ref("A")}},{${ref("B")}}]}""",
                """{"anyOf":[{${ref("A")}},{${ref("B")}}]}""",
                listOf("C components/schemas/A"),
                listOf("B components/schemas/A"),
                """{"A":{"type":"string"},"B":{"type":"integer"}}""",
                """{"A":{"type":["string","null"]},"B":{"type":"integer"}}""",
            ),
        ).map { if (it.baselineSchemas == "{}") it.copy(baselineSchemas = nullable, currentSchemas = nullable) else it }

    /** A property named `id`, which `P` has too, added to `Q` where the parts of [schema] apply both to one place. */
    private fun shared(
        name: String,
        schema: String,
        others: String = "",
    ): Row =
        Row(
            name,
            schema,
            schema,
            listOf("B components/schemas/Q/properties/id"),
            listOf("B components/schemas/Q/properties/id"),
            """{"P":{${strings("id")},"required":["id"]},"Q":{${strings("n")}}$others}""",
            """{"P":{${strings("id")},"required":["id"]},"Q":{"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}$others}""",
        )

    /** Changes that are harmless by themselves, in schemas where another keyword applies to the same values. */
    private val entangled =
        listOf(
            shared("a property added to the items of two allOf members", """{"allOf":[{"items":{${ref("P")}}},{"items":{${ref("Q")}}}]}"""),
            shared(
                "a property added to the items beside a reference to a list",
                """{${ref("L")},"items":{${ref("Q")}}}""",
                ""","L":{"type":"array","items":{${ref("P")}}}""",
            ),
            shared(
                "a property added to the values of two maps in an allOf",
                """{"allOf":[{"additionalProperties":{${ref("P")}}},{"additionalProperties":{${ref("Q")}}}]}""",
            ),
            shared(
                "a property added to the values beside a reference to a map",
                """{${ref("M")},"additionalProperties":{${ref("Q")}}}""",
                ""","M":{"additionalProperties":{${ref("P")}}}""",
            ),
            Row(
                "a property that a removed allOf member named",
                """{"allOf":[{"properties":{"a":{"type":["string","null"]}}},{"minProperties":1}]}""",
                """{"properties":{"a":{"type":"string"}}}""",
                listOf("B s/properties/a", "B s/allOf/0", "B s/allOf/1"),
                listOf("B s/properties/a", "B s/allOf/0", "B s/allOf/1"),
            ),
            Row(
                "a property of a removed allOf member added to another member",
                """{"allOf":[{${ref("P")}},{${ref("Q")}},{"maxProperties":9}]}""",
                """{"allOf":[{${ref("Q")}},{"maxProperties":9}]}""",
                listOf("B s/allOf/0", "B components/schemas/Q/properties/id"),
                listOf("B s/allOf/0", "B components/schemas/Q/properties/id"),
                """{"P":{${strings("id")},"required":["id"]},"Q":{${strings("n")}}}""",
                """{"Q":{"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}}""",
            ),
            row(
                "a removed allOf member that refers to a schema with a property",
                """{"allOf":[{${ref("A")}},{"minProperties":1},{"maxProperties":9}]}""",
                """{"allOf":[{"minProperties":1},{"maxProperties":9}]}""",
                broken,
                "/allOf/0",
            ).copy(baselineSchemas = """{"A":{"items":{${ref("B")}}},"B":{${strings("id")}}}""", currentSchemas = "{}"),
            Row(
                "a property of a removed anyOf branch added to an allOf member",
                """{"anyOf":[{${ref("P")}},{"minProperties":1}],"allOf":[{${ref("Q")}}]}""",
                """{"anyOf":[{"minProperties":1}],"allOf":[{${ref("Q")}}]}""",
                listOf("B s/anyOf/0", "B components/schemas/Q/properties/id"),
                listOf("B s/anyOf/0", "B components/schemas/Q/properties/id"),
                """{"P":{${strings("id")}},"Q":{${strings("n")}}}""",
                """{"Q":{"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}}""",
            ),
            Row(
                "a property of a removed anyOf branch added to another branch",
                """{"anyOf":[{${ref("P")}},{${ref("Q")}},{"minProperties":1}]}""",
                """{"anyOf":[{${ref("Q")}},{"minProperties":1}]}""",
                listOf("B s/anyOf/0", "B components/schemas/Q/properties/id"),
                listOf("B s/anyOf/0", "B components/schemas/Q/properties/id"),
                """{"P":{${strings("id")}},"Q":{${strings("n")}}}""",
                """{"Q":{"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}}""",
            ),
            Row(
                "a property of a removed subtype added to another one that a discriminator selects",
                """{"oneOf":[{${ref("P")}},{${ref("Q")}}],"discriminator":{"propertyName":"t","mapping":{"p":"#/P","q":"#/Q"}}}""",
                """{"oneOf":[{${ref("Q")}}],"discriminator":{"propertyName":"t","mapping":{"q":"#/Q"}}}""",
                listOf("B s/oneOf/0", "B s/discriminator/mapping/p", "C components/schemas/Q/properties/id"),
                listOf("C s/oneOf/0", "C s/discriminator/mapping/p", "C components/schemas/Q/properties/id"),
                """{"P":{"type":"object",${strings("id")}},"Q":{"type":"object",${strings("n")}}}""",
                """{"Q":{"type":"object",${strings("n", "id")}}}""",
            ),
            row(
                "an allOf member with a property removed beside the only one that stays",
                """{"allOf":[{"type":"object",${strings("id")}},{"type":"object",${strings("q")}}]}""",
                """{"allOf":[{"type":"object",${strings("q")}}]}""",
                broken,
                "/allOf/0",
            ),
            row(
                "an allOf member with a limit removed so that a reference is left",
                """{"allOf":[{${ref("A")}},{"maxProperties":9}]}""",
                """{${ref("A")}}""",
                widened,
                "/allOf/1",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            row(
                "an allOf member that names the XML element removed so that a reference is left",
                """{"allOf":[{${ref("A")}},{"xml":{"name":"x"}}]}""",
                """{"allOf":[{${ref("A")}}]}""",
                broken,
                "/allOf/1",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            row(
                "an allOf member that names the XML element added beside a reference",
                """{"allOf":[{${ref("A")}}]}""",
                """{"allOf":[{${ref("A")}},{"xml":{"name":"x"}}]}""",
                broken,
                "/allOf/1",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            row(
                "an anyOf branch removed behind one for null",
                """{"anyOf":[{"type":"null"},{"type":"string"},{"type":"integer"},{"type":"boolean"}]}""",
                """{"anyOf":[{"type":"null"},{"type":"string"},{"type":"integer"}]}""",
                narrowed,
                "/anyOf/3",
            ),
            row(
                "a type in the only schema beside a branch for null",
                """{"anyOf":[{"type":"null"},{"properties":{"id":{"type":"string"}}}]}""",
                """{"anyOf":[{"type":"null"},{"properties":{"id":{"type":"integer"}}}]}""",
                broken,
                "/anyOf/1/properties/id/type",
            ),
            row(
                "an exclusive bound that conflicts with the target of its reference",
                """{${ref("A")},"exclusiveMinimum":1}""",
                """{"exclusiveMinimum":1}""",
                broken,
                "/exclusiveMinimum",
            ).copy(baselineSchemas = """{"A":{"minimum":5}}"""),
            row(
                "a limit added as a second allOf member",
                """{"allOf":[{"type":"object",${strings("q")}}]}""",
                """{"allOf":[{"type":"object",${strings("q")}},{"maxProperties":9}]}""",
                narrowed,
                "/allOf/1",
            ),
            row(
                "a property added to the only inline allOf member",
                """{"allOf":[{${ref("A")}},{${strings("n")}}]}""",
                """{"allOf":[{${ref("A")}},{${strings("n", "m")}}]}""",
                listOf("C") to listOf("C"),
                "/allOf/1/properties/m",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            row(
                "other items in the only inline allOf member",
                """{"allOf":[{${ref("A")}},{"items":{"type":"string"}}]}""",
                """{"allOf":[{${ref("A")}},{"items":{"type":"integer"}}]}""",
                broken,
                "/allOf/1/items/type",
            ).copy(baselineSchemas = """{"A":{"minItems":1}}""", currentSchemas = """{"A":{"minItems":1}}"""),
            row(
                "a property added beside an allOf that names it",
                """{"allOf":[{${ref("A")}}],${strings("n")}}""",
                """{"allOf":[{${ref("A")}}],"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}""",
                broken,
                "/properties/id",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            row(
                "a property added beside a reference that names it",
                """{${ref("A")},${strings("n")}}""",
                """{${ref("A")},"properties":{"n":{"type":"string"},"id":{"type":"integer"}}}""",
                broken,
                "/properties/id",
            ).copy(baselineSchemas = """{"A":{${strings("id")}}}""", currentSchemas = """{"A":{${strings("id")}}}"""),
            Row(
                "a property added to one allOf member that another names",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                listOf("B components/schemas/B/properties/id"),
                listOf("B components/schemas/B/properties/id"),
                """{"A":{${strings("id")}},"B":{${strings("n")}}}""",
                """{"A":{${strings("id")}},"B":{${strings("n", "id")}}}""",
            ),
            Row(
                "a property added to one allOf member that no other names",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                listOf("C components/schemas/B/properties/m"),
                listOf("C components/schemas/B/properties/m"),
                """{"A":{${strings("id")}},"B":{${strings("n")}}}""",
                """{"A":{${strings("id")}},"B":{${strings("n", "m")}}}""",
            ),
            Row(
                "a property added to an allOf member beside one with additional properties",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                """{"allOf":[{${ref("A")}},{${ref("B")}}]}""",
                listOf("B components/schemas/B/properties/id"),
                listOf("B components/schemas/B/properties/id"),
                """{"A":{"additionalProperties":{"type":"string"}},"B":{}}""",
                """{"A":{"additionalProperties":{"type":"string"}},"B":{"properties":{"id":{"type":"integer"}}}}""",
            ),
            Row(
                "a property added behind a reference beside unevaluatedProperties",
                """{${ref("A")},"unevaluatedProperties":false}""",
                """{${ref("A")},"unevaluatedProperties":false}""",
                listOf("B components/schemas/A/properties/b"),
                listOf("B components/schemas/A/properties/b"),
                """{"A":{${strings("a")}}}""",
                """{"A":{${strings("a", "b")}}}""",
            ),
            row(
                "an allOf branch added beside unevaluatedProperties",
                """{"allOf":[{${ref("A")}}],"unevaluatedProperties":false}""",
                """{"allOf":[{${ref("A")}},{${ref("B")}}],"unevaluatedProperties":false}""",
                broken,
                "/allOf/1",
            ).copy(baselineSchemas = nullable, currentSchemas = nullable),
            Row(
                "any additional properties removed beside unevaluatedProperties",
                """{"allOf":[{${ref("A")}}],"unevaluatedProperties":false}""",
                """{"allOf":[{${ref("A")}}],"unevaluatedProperties":false}""",
                listOf("B components/schemas/A/additionalProperties"),
                listOf("B components/schemas/A/additionalProperties"),
                """{"A":{"additionalProperties":true}}""",
                """{"A":{}}""",
            ),
            row(
                "any items removed beside unevaluatedItems",
                """{"items":{},"unevaluatedItems":false}""",
                """{"unevaluatedItems":false}""",
                broken,
                "/items",
            ),
            row("any items removed", """{"items":{}}""", "{}", same),
            row(
                "a restriction beside a recursive reference",
                "{}",
                """{${ref("A")}}""",
                narrowed,
                "/additionalProperties/type",
            ).copy(
                baselineSchemas = """{"A":{"additionalProperties":{${ref("A")},"type":"object"}}}""",
                currentSchemas = """{"A":{"additionalProperties":{${ref("A")},"type":"object"}}}""",
            ),
        )

    @TestFactory
    fun `a schema change is classified by what a client can still send and receive`(): List<DynamicTest> =
        (keywords + nullsAlone + versions + references + nulls + entangled).flatMap { row ->
            listOf(Direction.REQUEST to row.request, Direction.RESPONSE to row.response).map { (direction, expected) ->
                dynamicTest("${row.name} in a ${direction.name.lowercase()}") {
                    val changes =
                        SchemaComparison(
                            document(row.baselineSchemas, row.baselineVersion),
                            document(row.currentSchemas, row.currentVersion),
                        ).compare(Json.parseToJsonElement(row.baseline), Json.parseToJsonElement(row.current), direction, "#/s")
                            .listed

                    assertEquals(
                        expected,
                        changes.map { "${it.severity.name.take(1)} ${it.pointer.removePrefix("#/")}" },
                    )
                }
            }
        }

    @Test
    fun `a removed round enum number is reported without an exponent`() {
        val changes = compare("""{"enum":[1,100]}""", """{"enum":[1]}""", Direction.REQUEST, "{}", "{}")

        assertEquals(listOf("the enum value 100 was removed"), changes.map { it.message })
    }

    @Test
    fun `an enum of one text replaced by one of null is reported in words`() {
        val changes = compare("""{"enum":[""]}""", """{"enum":[null]}""", Direction.REQUEST, "{}", "{}")
        val back = compare("""{"enum":[null]}""", """{"enum":[""]}""", Direction.REQUEST, "{}", "{}")

        assertEquals(
            listOf("null is now allowed", "the type was narrowed to [null]", "the enum values gave way to null"),
            changes.map { it.message },
        )
        assertEquals(
            listOf("null is no longer allowed", "the type was widened from [null]", "the value is now restricted to an enum"),
            back.map { it.message },
        )
    }

    @TestFactory
    fun `a reference that cannot be followed fails naming it`(): List<DynamicTest> =
        listOf(
            Unfollowable("a missing target", "#/components/schemas/A", """{}""", "has no target"),
            Unfollowable(
                "a loop",
                "#/components/schemas/A",
                """{"A":{"${'$'}ref":"#/components/schemas/A"}}""",
                "leads back to itself",
            ),
            Unfollowable("a missing anchor", "#Gone", """{}""", "has no target"),
            Unfollowable(
                "an anchor declared twice",
                "#Two",
                """{"A":{"${'$'}anchor":"Two"},"B":{"${'$'}anchor":"Two"}}""",
                "has more than one target",
            ),
        ).map { (name, ref, schemas, reason) ->
            dynamicTest(name) {
                val schema = """{"${'$'}ref":"$ref"}"""

                val failure =
                    assertFailsWith<DocumentException> { compare(schema, schema, Direction.REQUEST, schemas, schemas) }

                assertContains(failure.message.orEmpty(), "'$ref' in the baseline document $reason")
            }
        }

    @Test
    fun `documents needing too many comparisons fail`() {
        val schema = (0..100_000).joinToString(",", """{"properties":{""", "}}") { """"p$it":{}""" }

        val failure = assertFailsWith<DocumentException> { compare(schema, schema, Direction.REQUEST, "{}", "{}") }

        assertContains(failure.message.orEmpty(), "more than 100000 schema comparisons")
    }

    private fun compare(
        baseline: String,
        current: String,
        direction: Direction,
        baselineSchemas: String,
        currentSchemas: String,
    ): List<Change> =
        SchemaComparison(document(baselineSchemas), document(currentSchemas))
            .compare(Json.parseToJsonElement(baseline), Json.parseToJsonElement(current), direction, "#/s")
            .listed

    private fun document(
        schemas: String,
        version: String = "3.1.0",
    ): JsonObject = Json.parseToJsonElement("""{"openapi":"$version","components":{"schemas":$schemas}}""") as JsonObject
}
