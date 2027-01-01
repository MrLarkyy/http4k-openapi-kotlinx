package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OpenApiComparisonTest {
    /** [expected] lists the changes as `<B, C or N> <pointer>`. */
    private data class Row(
        val name: String,
        val baseline: String,
        val current: String,
        val expected: List<String>,
        val baselineVersion: String = "3.1.0",
        val currentVersion: String = "3.1.0",
    )

    private fun document(
        members: String,
        version: String = "3.1.0",
    ): JsonObject = Json.parseToJsonElement("""{"openapi":"$version",$members}""") as JsonObject

    private fun path(item: String): String = """"paths":{"/a":$item}"""

    private fun get(operation: String): String = path("""{"get":$operation}""")

    private fun parameter(members: String): String = get("""{"parameters":[{$members}]}""")

    private fun body(members: String): String = get("""{"requestBody":{$members}}""")

    private fun ok(response: String): String = get("""{"responses":{"200":$response}}""")

    private fun json(schema: String): String = """"content":{"application/json":{"schema":$schema}}"""

    private val at = "/paths/~1a/get"
    private val media = "content/application~1json"
    private val query = """"name":"q","in":"query""""

    private val structure =
        listOf(
            Row("a removed path", path("{}"), """"paths":{}""", listOf("B /paths/~1a")),
            Row("an added path", """"paths":{}""", path("{}"), listOf("C /paths/~1a")),
            Row(
                "a renamed template",
                """"paths":{"/a/{x}":{}}""",
                """"paths":{"/a/{y}":{}}""",
                listOf("B /paths/~1a~1{x}", "C /paths/~1a~1{y}"),
            ),
            Row("a removed operation", path("""{"get":{},"put":{}}"""), get("{}"), listOf("B /paths/~1a/put")),
            Row("an added operation", get("{}"), path("""{"get":{},"put":{}}"""), listOf("C /paths/~1a/put")),
            Row("a removed query operation", path("""{"query":{}}"""), path("{}"), listOf("B /paths/~1a/query")),
            Row(
                "a removed additional operation",
                path("""{"additionalOperations":{"COPY":{}}}"""),
                path("{}"),
                listOf("B /paths/~1a/additionalOperations/COPY"),
            ),
        )

    private val parameters =
        listOf(
            Row("a removed parameter", parameter(query), get("{}"), listOf("B $at/parameters/0")),
            Row("an added optional parameter", get("{}"), parameter(query), listOf("C $at/parameters/0")),
            Row("an added required parameter", get("{}"), parameter("""$query,"required":true"""), listOf("B $at/parameters/0")),
            Row(
                "a parameter made required",
                parameter(query),
                parameter("""$query,"required":true"""),
                listOf("B $at/parameters/0/required"),
            ),
            Row(
                "a parameter made optional",
                parameter("""$query,"required":true"""),
                parameter(query),
                listOf("C $at/parameters/0/required"),
            ),
            Row(
                "a narrowed parameter type",
                parameter("""$query,"schema":{"type":"number"}"""),
                parameter("""$query,"schema":{"type":"integer"}"""),
                listOf("B $at/parameters/0/schema/type"),
            ),
            Row(
                "another style",
                parameter(query),
                parameter("""$query,"style":"spaceDelimited""""),
                listOf("B $at/parameters/0/style", "B $at/parameters/0/style"),
            ),
            Row(
                "a parameter moved to the path",
                parameter(query),
                path("""{"parameters":[{$query}],"get":{}}"""),
                emptyList(),
            ),
            Row(
                "a header written in another case",
                parameter(""""name":"X-Id","in":"header""""),
                parameter(""""name":"x-id","in":"header""""),
                emptyList(),
            ),
            Row(
                "a narrowed querystring parameter",
                parameter(""""name":"all","in":"querystring",${json("""{"type":"number"}""")}"""),
                parameter(""""name":"all","in":"querystring",${json("""{"type":"integer"}""")}"""),
                listOf("B $at/parameters/0/$media/schema/type"),
            ),
        )

    private val bodies =
        listOf(
            Row("a removed request body", body(json("{}")), get("{}"), listOf("B $at/requestBody")),
            Row("an added optional request body", get("{}"), body(json("{}")), listOf("C $at/requestBody")),
            Row("an added required request body", get("{}"), body(""""required":true"""), listOf("B $at/requestBody")),
            Row(
                "a request body made required",
                body(""""required":false"""),
                body(""""required":true"""),
                listOf("B $at/requestBody/required"),
            ),
            Row(
                "a removed request media type",
                body(""""content":{"application/json":{},"text/plain":{}}"""),
                body(""""content":{"application/json":{}}"""),
                listOf("B $at/requestBody/content/text~1plain"),
            ),
            Row(
                "an added request media type",
                body(""""content":{"application/json":{}}"""),
                body(""""content":{"application/json":{},"text/plain":{}}"""),
                listOf("C $at/requestBody/content/text~1plain"),
            ),
            Row(
                "a narrowed item schema",
                body(""""content":{"application/jsonl":{"itemSchema":{"type":"number"}}}"""),
                body(""""content":{"application/jsonl":{"itemSchema":{"type":"integer"}}}"""),
                listOf("B $at/requestBody/content/application~1jsonl/itemSchema/type"),
            ),
            Row(
                "a changed encoding",
                body(""""content":{"multipart/form-data":{"encoding":{"a":{"contentType":"text/plain"}}}}"""),
                body(""""content":{"multipart/form-data":{"encoding":{"a":{"contentType":"image/png"}}}}"""),
                listOf("B $at/requestBody/content/multipart~1form-data/encoding"),
            ),
            Row(
                "a changed item encoding",
                body(""""content":{"multipart/mixed":{"itemEncoding":{"contentType":"text/plain"}}}"""),
                body(""""content":{"multipart/mixed":{"itemEncoding":{"contentType":"image/png"}}}"""),
                listOf("B $at/requestBody/content/multipart~1mixed/itemEncoding"),
            ),
            Row(
                "a changed prefix encoding",
                body(""""content":{"multipart/mixed":{"prefixEncoding":[{"contentType":"text/plain"}]}}"""),
                body(""""content":{"multipart/mixed":{"prefixEncoding":[{"contentType":"image/png"}]}}"""),
                listOf("B $at/requestBody/content/multipart~1mixed/prefixEncoding"),
            ),
        )

    private val responses =
        listOf(
            Row("a removed success response", ok("{}"), get("{}"), listOf("B $at/responses/200")),
            Row("a removed error response", get("""{"responses":{"404":{}}}"""), get("{}"), listOf("C $at/responses/404")),
            Row("an added response", get("{}"), ok("{}"), listOf("C $at/responses/200")),
            Row(
                "a removed response property",
                ok("""{${json("""{"properties":{"p":{}}}""")}}"""),
                ok("""{${json("""{"properties":{}}""")}}"""),
                listOf("B $at/responses/200/$media/schema/properties/p"),
            ),
            Row(
                "a widened response type",
                ok("""{${json("""{"type":"integer"}""")}}"""),
                ok("""{${json("""{"type":"number"}""")}}"""),
                listOf("B $at/responses/200/$media/schema/type"),
            ),
            Row(
                "changed headers and links",
                ok("""{"headers":{"a":{}},"links":{"b":{}}}"""),
                ok("{}"),
                listOf("N $at/responses/200/headers", "N $at/responses/200/links"),
            ),
            Row(
                "a changed target of an unchanged header",
                ok("""{"headers":{"a":{"${'$'}ref":"#/components/headers/H"}}}""") +
                    ""","components":{"headers":{"H":{"required":true}}}""",
                ok("""{"headers":{"a":{"${'$'}ref":"#/components/headers/H"}}}""") +
                    ""","components":{"headers":{"H":{}}}""",
                listOf("N #/components/headers/H"),
            ),
            Row("changed callbacks", get("""{"callbacks":{"a":{}}}"""), get("{}"), listOf("N $at/callbacks")),
            Row("changed webhooks", """"webhooks":{"a":{}}""", """"webhooks":{}""", listOf("N /webhooks")),
        )

    private fun servers(url: String): String = """"servers":[{"url":"$url"}]"""

    private val variableServers = """"servers":[{"url":"/x"},{"url":"/{v}","variables":{"v":{"default":"b"}}}]"""

    private val serverRows =
        listOf(
            Row("a changed server", servers("/v1"), servers("/v2"), listOf("B /servers", "C /servers")),
            Row("the default server written out", get("{}"), get("{}") + "," + servers("/"), emptyList()),
            Row(
                "a changed server of a path",
                path("""{${servers("/v1")}}"""),
                path("""{${servers("/v2")}}"""),
                listOf("B /paths/~1a/servers", "C /paths/~1a/servers"),
            ),
            Row(
                "a server declared for one operation",
                get("{}") + "," + servers("/v1"),
                get("""{${servers("/v2")}}""") + "," + servers("/v1"),
                listOf("B $at/servers", "C $at/servers"),
            ),
            Row(
                "changed server variables",
                """"servers":[{"url":"/{v}","variables":{"v":{"default":"a"}}}]""",
                """"servers":[{"url":"/{v}","variables":{"v":{"default":"b"}}}]""",
                listOf("N /servers/0/variables"),
            ),
            Row(
                "the servers of an operation replaced by those of the document with another variable",
                get("""{"servers":[{"url":"/{v}","variables":{"v":{"default":"a"}}}]}""") + "," + variableServers,
                get("{}") + "," + variableServers,
                listOf("C $at/servers", "N /servers/1/variables"),
            ),
            Row(
                "a renamed operation id",
                get("""{"operationId":"a"}"""),
                get("""{"operationId":"b"}"""),
                listOf("N $at/operationId"),
            ),
            Row(
                "reserved characters no longer allowed",
                parameter("""$query,"allowReserved":true"""),
                parameter(query),
                listOf("B $at/parameters/0/allowReserved"),
            ),
        )

    private val bearer = """"security":[{"bearer":[]}]"""

    private val keyScheme = """"components":{"securitySchemes":{"key":{"type":"apiKey","in":"header","name":"a"}}}"""
    private val bearerScheme = """"components":{"securitySchemes":{"bearer":{"type":"http","scheme":"bearer"}}}"""

    // The operation of the callback refers to the callback again.
    private val recursiveWebhook =
        """"webhooks":{"w":{"post":{"callbacks":{"c":{"${'$'}ref":"#/components/callbacks/C"}}}}}"""
    private val callbacks =
        """{"C":{"{url}":{"post":{$bearer,"callbacks":{"c":{"${'$'}ref":"#/components/callbacks/C"}}}}}}"""

    private val describedCallback =
        """{"callbacks":{"c":{"${'$'}ref":"#/components/callbacks/C","summary":"s","description":"d","x-a":1}}}"""

    private val securityRows =
        listOf(
            Row("security added to an open operation", get("{}"), get("{$bearer}"), listOf("B $at/security")),
            Row("security removed", get("{$bearer}"), get("""{"security":[]}"""), listOf("C $at/security")),
            Row("security inherited from the document", get("{}"), get("{}") + ",$bearer", listOf("B /security")),
            Row("the same security declared on the operation", get("{}") + ",$bearer", get("{$bearer}"), emptyList()),
            Row(
                "another accepted alternative",
                get("{$bearer}"),
                get("""{"security":[{"bearer":[]},{"key":[]}]}"""),
                listOf("C $at/security"),
            ),
            Row(
                "an additional scope",
                get("""{"security":[{"oauth":["read"]}]}"""),
                get("""{"security":[{"oauth":["read","write"]}]}"""),
                listOf("B $at/security"),
            ),
            Row(
                "a renamed key header",
                """"components":{"securitySchemes":{"key":{"type":"apiKey","in":"header","name":"a"}}}""",
                """"components":{"securitySchemes":{"key":{"type":"apiKey","in":"header","name":"b"}}}""",
                listOf("B /components/securitySchemes/key/name"),
            ),
            Row(
                "a removed scheme the document still requires",
                """"security":[{"key":[]}],$keyScheme""",
                """"security":[{"key":[]}]""",
                listOf("B /components/securitySchemes/key"),
            ),
            Row(
                "a removed scheme an operation still requires",
                get("{$bearer}") + ",$bearerScheme",
                get("{$bearer}"),
                listOf("B /components/securitySchemes/bearer"),
            ),
            Row(
                "a removed scheme a callback of a webhook still requires",
                """$recursiveWebhook,"components":{"callbacks":$callbacks,"securitySchemes":{"bearer":{}}}""",
                """$recursiveWebhook,"components":{"callbacks":$callbacks}""",
                listOf("B /components/securitySchemes/bearer"),
            ),
            Row("a removed scheme nothing requires", keyScheme, """"components":{}""", listOf("C /components/securitySchemes/key")),
            Row(
                "a removed scheme beside an external callback",
                get("""{"callbacks":{"c":{"${'$'}ref":"https://api.invalid/c.json"}}}""") + ",$keyScheme",
                get("""{"callbacks":{"c":{"${'$'}ref":"https://api.invalid/c.json"}}}""") + ""","components":{}""",
                listOf("C /components/securitySchemes/key", "B $at/callbacks/c/${'$'}ref"),
            ),
            Row(
                "a removed scheme a described callback reference still requires",
                get(describedCallback) + ""","components":{"callbacks":$callbacks,"securitySchemes":{"bearer":{}}}""",
                get(describedCallback) + ""","components":{"callbacks":$callbacks}""",
                listOf("B /components/securitySchemes/bearer"),
            ),
        )

    private val node = """{"properties":{"next":{"${'$'}ref":"#/components/schemas/Node"}},"type":"object"}"""

    private val otherKey = """"B":{"${'$'}id":"https://a.invalid/b","${'$'}anchor":"Key","type":"string"}"""

    /** Schema `A` with the [id] refers to its own anchor `Key` of the [type]; `B` has another `Key`. */
    private fun identified(
        id: String,
        type: String,
    ): String =
        ""","components":{"schemas":{"A":{"${'$'}id":"$id","properties":{
            "key":{"${'$'}anchor":"Key","type":"$type"},"same":{"${'$'}ref":"#Key"}}},$otherKey}}"""

    /** Schema `A` without an id has the anchor `Key` of the [type]; `B` has another `Key`. */
    private fun anchored(type: String): String = ""","components":{"schemas":{"A":{"${'$'}anchor":"Key","type":"$type"},$otherKey}}"""

    /** A response of schema `A`, which has an `$id` and the [members]; [others] are further schemas. */
    private fun resource(
        members: String,
        others: String,
    ): String =
        ok("""{${json("""{"${'$'}ref":"#/components/schemas/A"}""")}}""") +
            ""","components":{"schemas":{"A":{"${'$'}id":"https://a.invalid/a",$members},$others}}"""

    /** The schema has a definition of the [own] type and refers to it and to a component of the [shared] type. */
    private fun definitions(
        own: String,
        shared: String,
    ): String =
        resource(
            """"properties":{"own":{"${'$'}ref":"#/${'$'}defs/X"},"shared":{"${'$'}ref":"#/components/schemas/B"}},
                "${'$'}defs":{"X":{"type":"$own"}}""",
            """"B":{"type":"$shared"}""",
        )

    /** The schema has another one with a relative `$id`, whose anchor `Key` is of the [type]. */
    private fun nestedResource(type: String): String =
        resource(
            """"properties":{"in":{"${'$'}id":"in","properties":{
                "key":{"${'$'}anchor":"Key","type":"$type"},"same":{"${'$'}ref":"#Key"}}}}""",
            otherKey,
        )

    /** The schema refers to `B` by its `$id`. */
    private fun byId(other: String): String = resource(""""properties":{"p":{"${'$'}ref":"https://a.invalid/b"}}""", """"B":{$other}""")

    private val inlined =
        """{${json("""{"${'$'}id":"https://a.invalid/list","properties":{"next":{"${'$'}ref":"#"}}}""")}}"""

    private val header = ok("""{"headers":{"h":{"schema":{"${'$'}ref":"https://a.invalid/b"}}}}""")

    /** A schema whose discriminator names a schema in `info` that is not a branch of its union. */
    private val mapped =
        """{"oneOf":[{"type":"object"}],"discriminator":{"propertyName":"k","mapping":{"a":"#/info/x-s/Leaf"}}}"""

    private val references =
        listOf(
            Row(
                "a changed definition of a schema with an id",
                definitions("integer", "string"),
                definitions("number", "string"),
                listOf("B #/components/schemas/A/${'$'}defs", "B https://a.invalid/a#/${'$'}defs/X/type"),
            ),
            Row(
                "a changed component that a schema with an id refers to",
                definitions("string", "integer"),
                definitions("string", "number"),
                listOf("B #/components/schemas/B/type"),
            ),
            Row(
                "a changed anchor of a schema with an id in another one",
                nestedResource("integer"),
                nestedResource("number"),
                listOf("B #/components/schemas/A/properties/in/properties/key/type", "B https://a.invalid/in#Key/type"),
            ),
            Row(
                "a changed target of a reference by id",
                byId(""""${'$'}id":"https://a.invalid/b","type":"string""""),
                byId(""""${'$'}id":"https://a.invalid/b","type":"integer""""),
                listOf("B https://a.invalid/b#/type"),
            ),
            Row(
                "a reference by an id that no schema has any more",
                byId(""""${'$'}id":"https://a.invalid/b","type":"string""""),
                byId(""""type":"string""""),
                listOf("B #/components/schemas/A/properties/p", "B /components/schemas/A/properties/p/${'$'}ref"),
            ),
            Row(
                "an unchanged recursive schema with an id written out twice",
                get("""{"responses":{"200":$inlined,"201":$inlined}}"""),
                get("""{"responses":{"200":$inlined,"201":$inlined}}"""),
                emptyList(),
            ),
            Row(
                "a referenced response",
                ok("""{"${'$'}ref":"#/components/responses/R"}""") +
                    ""","components":{"responses":{"R":{${json("{}")}}}}""",
                ok("""{${json("{}")}}"""),
                emptyList(),
            ),
            Row(
                "an unchanged recursive schema",
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/Node"}""")}}""") + ""","components":{"schemas":{"Node":$node}}""",
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/Node"}""")}}""") + ""","components":{"schemas":{"Node":$node}}""",
                emptyList(),
            ),
            Row(
                "a nullable type written as 3.0 and as 3.1",
                ok("""{${json("""{"type":"string","nullable":true}""")}}"""),
                ok("""{${json("""{"type":["string","null"]}""")}}"""),
                emptyList(),
                baselineVersion = "3.0.3",
            ),
            Row(
                "a changed version beside a reference to the whole document",
                ok("""{${json("""{"${'$'}ref":"#"}""")}}""") + ""","info":{"version":"1"}""",
                ok("""{${json("""{"${'$'}ref":"#"}""")}}""") + ""","info":{"version":"2"}""",
                emptyList(),
            ),
            Row(
                "a changed target of an anchor that two schemas with an id declare",
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/A"}""")}}""") + identified("https://a.invalid/a", "integer"),
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/A"}""")}}""") + identified("https://a.invalid/a", "number"),
                listOf("B #/components/schemas/A/properties/key/type", "B https://a.invalid/a#Key/type"),
            ),
            Row(
                "an unchanged anchor of a schema with a percent-encoded id",
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/A"}""")}}""") + identified("a%20b", "integer"),
                ok("""{${json("""{"${'$'}ref":"#/components/schemas/A"}""")}}""") + identified("a%20b", "integer"),
                emptyList(),
            ),
            Row(
                "a changed target of an anchor outside the schemas with an id",
                ok("""{${json("""{"${'$'}ref":"#Key"}""")}}""") + anchored("integer"),
                ok("""{${json("""{"${'$'}ref":"#Key"}""")}}""") + anchored("number"),
                listOf("B #Key/type"),
            ),
            Row(
                "another external parameter",
                get("""{"parameters":[{"${'$'}ref":"https://api.invalid/p.json"}]}"""),
                get("""{"parameters":[{"${'$'}ref":"https://api.invalid/q.json"}]}"""),
                listOf("B $at/parameters/0", "B $at/parameters/0", "B $at/parameters/0/${'$'}ref"),
            ),
            Row(
                "a header's reference by an id that only the generated document has",
                header + ""","components":{"schemas":{"B":{}}}""",
                header + ""","components":{"schemas":{"B":{"${'$'}id":"https://a.invalid/b"}}}""",
                listOf("B $at/responses/200/headers/h/schema/${'$'}ref", "N https://a.invalid/b"),
            ),
            Row(
                "an unchanged external response",
                ok("""{"${'$'}ref":"https://api.invalid/r.json"}"""),
                ok("""{"${'$'}ref":"https://api.invalid/r.json"}"""),
                emptyList(),
            ),
            Row(
                "an unchanged unknown member with a reference as an example",
                get("""{"other":{"example":{"${'$'}ref":"#/nowhere"}}}"""),
                get("""{"other":{"example":{"${'$'}ref":"#/nowhere"}}}"""),
                emptyList(),
            ),
            Row(
                "an unchanged link with a reference as a parameter value",
                ok("""{"links":{"l":{"parameters":{"p":{"${'$'}ref":"#/nowhere"}}}}}"""),
                ok("""{"links":{"l":{"parameters":{"p":{"${'$'}ref":"#/nowhere"}}}}}"""),
                emptyList(),
            ),
            Row(
                "an unchanged unknown keyword with a reference as an example",
                ok("""{${json("""{"not":{"example":{"${'$'}ref":"#/nowhere"}}}""")}}"""),
                ok("""{${json("""{"not":{"example":{"${'$'}ref":"#/nowhere"}}}""")}}"""),
                emptyList(),
            ),
            Row(
                "a changed schema in the info behind a dynamic reference",
                body(json("""{"${'$'}dynamicRef":"#/info/x-s/Leaf"}""")) + ""","info":{"x-s":{"Leaf":{"maxLength":9}}}""",
                body(json("""{"${'$'}dynamicRef":"#/info/x-s/Leaf"}""")) + ""","info":{"x-s":{"Leaf":{"maxLength":3}}}""",
                listOf("B $at/requestBody/$media/schema/${'$'}dynamicRef"),
            ),
            Row(
                "a changed schema in the info behind the mapping of a discriminator",
                body(json(mapped)) + ""","info":{"x-s":{"Leaf":{"maxLength":9}}}""",
                body(json(mapped)) + ""","info":{"x-s":{"Leaf":{"maxLength":3}}}""",
                listOf("B $at/requestBody/$media/schema/discriminator"),
            ),
            Row(
                "a changed title beside a dynamic reference",
                body(json("""{"${'$'}dynamicRef":"#/info/x-s/Leaf"}""")) + ""","info":{"title":"a"}""",
                body(json("""{"${'$'}dynamicRef":"#/info/x-s/Leaf"}""")) + ""","info":{"title":"b"}""",
                emptyList(),
            ),
        )

    private fun typed(type: String): String = """{${json("""{"type":"$type"}""")}}"""

    private fun answers(responses: String): String = get("""{"responses":{$responses}}""")

    private fun sent(content: String): String = body(""""content":{$content}""")

    private fun referring(
        referrer: String,
        components: String,
    ): String = """$referrer,"components":{$components}"""

    private fun users(
        more: String = "",
        id: String = "string",
    ): String =
        """"paths":{"/users/{id}":{"get":{"parameters":[{"name":"id","in":"path","required":true,""" +
            """"schema":{"type":"$id"}}],"responses":{"200":${typed("string")}}}}$more}"""

    private fun me(type: String): String = ""","/users/me":{"get":{"responses":{"200":${typed(type)}}}}"""

    private fun multipart(header: String): String =
        referring(
            sent(""""multipart/form-data":{"encoding":{"f":{"headers":{"X":{"${'$'}ref":"#/components/headers/H"}}}}}"""),
            """"headers":{"H":{$header}}""",
        )

    private val overridden = get("""{"parameters":[{"${'$'}ref":"#/components/parameters/P","required":false}]}""")

    /** A server whose URL is a variable with the default [value]. */
    private fun defaulting(value: String): String = """{"url":"/{v}","variables":{"v":{"default":"$value"}}}"""

    /** A path with two parameters, and one beside it that gives the second a fixed value and answers with [type]. */
    private fun fixed(type: String?): String {
        val parameters = listOf("id", "pid").map { """{"name":"$it","in":"path","required":true,"schema":{"type":"string"}}""" }
        val latest =
            type?.let { ""","/u/{id}/p/latest":{"get":{"parameters":[${parameters[0]}],"responses":{"200":${typed(it)}}}}""" }
        return """"paths":{"/u/{id}/p/{pid}":{"get":{"parameters":$parameters,"responses":{"200":${typed("string")}}}}""" +
            latest.orEmpty() + "}"
    }

    /** Responses with one schema each, those of [problems] beside the `default`. */
    private fun failing(vararg problems: String): String {
        val statuses = problems.map { it to "P" } + ("default" to "E")
        val responses = statuses.joinToString(",") { (status, name) -> """"$status":{${json(ref("#/components/schemas/$name"))}}""" }
        return referring(answers(responses), """"schemas":{"E":{"type":"integer"},"P":{"type":"string"}}""")
    }

    /** Responses with one encoding header that is shared and has the [description]. */
    private fun encoded(
        description: String,
        vararg statuses: String,
    ): String {
        val encoding = """"encoding":{"f":{"headers":{"X":{"${'$'}ref":"#/components/headers/H"}}}}"""
        val responses = statuses.joinToString(",") { """"$it":{"content":{"multipart/form-data":{$encoding}}}""" }
        return referring(answers(responses), """"headers":{"H":{"description":"$description"}}""")
    }

    private val cookie = """"name":"c","in":"cookie","style":"cookie""""

    private val coveredRows =
        listOf(
            Row(
                "one schema that contradicts the default for several statuses",
                failing(),
                failing("400", "404", "409"),
                listOf("B #/components/schemas/P/type"),
            ),
            Row(
                "one changed encoding header for several statuses that the default covered",
                encoded("a", "default"),
                encoded("b", "404", "409", "default"),
                listOf("B #/components/headers/H"),
            ),
            Row(
                "another response for a path that fixes one of the parameters of a template",
                fixed(null),
                fixed("integer"),
                listOf("B /paths/~1u~1{id}~1p~1latest/get/responses/200/$media/schema/type"),
            ),
            Row(
                "the same contract for a path that fixes one of the parameters of a template",
                fixed(null),
                fixed("string"),
                listOf("C /paths/~1u~1{id}~1p~1latest"),
            ),
            Row(
                "another response and another parameter name for a path template",
                """"paths":{"/a/{id}":{"get":{"responses":{"200":${typed("string")}}}}}""",
                """"paths":{"/a/{x}":{"get":{"responses":{"200":${typed("integer")}}}}}""",
                listOf("B /paths/~1a~1{id}", "C /paths/~1a~1{x}"),
            ),
            Row(
                "a cookie style no longer exploded, as it is by default",
                parameter(cookie),
                parameter("""$cookie,"explode":false"""),
                listOf("B $at/parameters/0/explode"),
                baselineVersion = "3.2.0",
                currentVersion = "3.2.0",
            ),
            Row(
                "the default of a cookie style written out",
                parameter(cookie),
                parameter("""$cookie,"explode":true"""),
                emptyList(),
                baselineVersion = "3.2.0",
                currentVersion = "3.2.0",
            ),
            Row(
                "another schema for a status that the default covered",
                answers(""""default":${typed("string")}"""),
                answers(""""default":${typed("string")},"200":${typed("integer")}"""),
                listOf("B $at/responses/200/$media/schema/type"),
            ),
            Row(
                "the same schema for a status that a range covered",
                answers(""""2XX":${typed("string")}"""),
                answers(""""2XX":${typed("string")},"200":${typed("string")}"""),
                listOf("C $at/responses/200"),
            ),
            Row(
                "another schema for a media type that a range covered",
                sent(""""application/*":{"schema":{"type":"string"}}"""),
                sent(""""application/*":{"schema":{"type":"string"}},"application/json":{"schema":{"type":"integer"}}"""),
                listOf("B $at/requestBody/$media/schema/type"),
            ),
            Row(
                "the same schema for a media type that a range covered",
                sent(""""*/*":{"schema":{"type":"string"}}"""),
                sent(""""*/*":{"schema":{"type":"string"}},"application/json":{"schema":{"type":"string"}}"""),
                listOf("C $at/requestBody/$media"),
            ),
            Row(
                "another schema for a media type with parameters that the plain one covered",
                sent(""""application/json":{"schema":{"type":"string"}}"""),
                sent(""""application/json":{"schema":{"type":"string"}},"application/json;v=2":{"schema":{"type":"integer"}}"""),
                listOf("B $at/requestBody/$media;v=2/schema/type"),
            ),
            Row(
                "another schema for a media type with parameters that both the plain one and a range covered",
                answers(""""200":{"content":{"*/*":{},"application/json":{"schema":{"type":"string"}}}}"""),
                answers(
                    """"200":{"content":{"*/*":{},"application/json":{"schema":{"type":"string"}},
                        "application/json ; v=2":{"schema":{"type":"integer"}}}}""",
                ),
                listOf("B $at/responses/200/$media ; v=2/schema/type"),
            ),
            Row(
                "the same schema for a media type with parameters that the plain one covered",
                sent(""""application/json":{"schema":{"type":"string"}}"""),
                sent(""""application/json":{"schema":{"type":"string"}},"application/json;v=2":{"schema":{"type":"string"}}"""),
                listOf("C $at/requestBody/$media;v=2"),
            ),
            Row(
                "the only response redirecting replaced by a success",
                answers(""""302":{}"""),
                answers(""""200":{}"""),
                listOf("C $at/responses/200", "B $at/responses/302"),
            ),
            Row(
                "another schema in a range that now covers a removed error",
                answers(""""404":${typed("string")}"""),
                answers(""""4XX":${typed("integer")}"""),
                listOf("B $at/responses/404/$media/schema/type", "C $at/responses/4XX"),
            ),
            Row(
                "the same schema in a range that now covers a removed error",
                answers(""""404":${typed("string")}"""),
                answers(""""4XX":${typed("string")}"""),
                listOf("C $at/responses/404", "C $at/responses/4XX"),
            ),
            Row(
                "a changed parameter behind a reference with an ignored member",
                referring(overridden, """"parameters":{"P":{$query}}"""),
                referring(overridden, """"parameters":{"P":{$query,"required":true}}"""),
                listOf("B $at/parameters/0/required"),
            ),
            Row(
                "a changed member that is ignored beside a response reference",
                referring(ok("""{"${'$'}ref":"#/components/responses/R","x-a":1,"headers":{}}"""), """"responses":{"R":{}}"""),
                referring(ok("""{"${'$'}ref":"#/components/responses/R","x-a":2}"""), """"responses":{"R":{}}"""),
                listOf("B $at/responses/200"),
            ),
            Row(
                "a path item that conflicts with the member beside its reference",
                referring(path("""{"${'$'}ref":"#/components/pathItems/I","parameters":[]}"""), """"pathItems":{"I":{}}"""),
                referring(
                    path("""{"${'$'}ref":"#/components/pathItems/I","parameters":[]}"""),
                    """"pathItems":{"I":{"parameters":[{$query}]}}""",
                ),
                listOf("B /paths/~1a"),
            ),
            Row(
                "an encoding header changed behind a reference",
                multipart(""""schema":{"type":"string"}"""),
                multipart(""""required":true,"schema":{"type":"string"}"""),
                listOf("B #/components/headers/H"),
            ),
            Row(
                "another response for a concrete path that a template covered",
                users(),
                users(me("integer")),
                listOf("B /paths/~1users~1me/get/responses/200/$media/schema/type"),
            ),
            Row("the same contract for a concrete path", users(), users(me("string")), listOf("C /paths/~1users~1me")),
            Row(
                "another response for an operation added to a concrete path that a template covered",
                users(""","/users/me":{}"""),
                users(me("integer")),
                listOf("B /paths/~1users~1me/get/responses/200/$media/schema/type"),
            ),
            Row(
                "a concrete path that an integer template cannot take",
                users(id = "integer"),
                users(me("integer"), id = "integer"),
                listOf("C /paths/~1users~1me"),
            ),
            Row(
                "a changed list with a parameter listed twice",
                get("""{"parameters":[{$query},{$query}]}"""),
                get("""{"parameters":[{$query,"required":true},{$query}]}"""),
                listOf("B $at/parameters/1"),
            ),
            Row(
                "a changed list with a server URL listed twice",
                """"servers":[{"url":"/x","description":"a"},{"url":"/x"}]""",
                """"servers":[{"url":"/x","description":"b"},{"url":"/x"}]""",
                listOf("B /servers"),
            ),
            Row(
                "a changed variable of a server URL listed twice",
                """"servers":[${defaulting("a")},${defaulting("z")}]""",
                """"servers":[${defaulting("b")},${defaulting("z")}]""",
                listOf("B /servers"),
            ),
            Row(
                "an empty value now allowed",
                parameter(query),
                parameter("""$query,"allowEmptyValue":true"""),
                listOf("C $at/parameters/0/allowEmptyValue"),
            ),
            Row(
                "a changed member of a security scheme that is not compared",
                """"components":{"securitySchemes":{"k":{"type":"http","scheme":"bearer"}}}""",
                """"components":{"securitySchemes":{"k":{"type":"http","scheme":"bearer","bearerFormat":"JWT"}}}""",
                listOf("N /components/securitySchemes/k/bearerFormat"),
            ),
        )

    private val holding = """{"schema":{"type":"object","properties":{"q":{"type":"string"}}}}"""
    private val lacking = """{"schema":{"type":"object"}}"""
    private val lost = "schema/properties/q"

    private fun content(mediaType: String): String = """{"content":{"application/json":$mediaType}}"""

    /** A template whose operation has the [members] and answers with `q`, and the paths of [more]. */
    private fun templated(
        template: String,
        more: String = "",
        members: String = "",
    ): String = """"paths":{"$template":{"get":{$members"responses":{"200":${content(holding)}}}}$more}"""

    private fun concrete(
        path: String,
        mediaType: String,
    ): String = ""","$path":{"get":{"responses":{"200":${content(mediaType)}}}}"""

    /** What an added element lacks of the one that covered it is listed where the baseline has it. */
    private val lostRows =
        listOf(
            Row(
                "a status without a property of the range that covered it",
                answers(""""2XX":${content(holding)}"""),
                answers(""""2XX":${content(holding)},"200":${content(lacking)}"""),
                listOf("B $at/responses/2XX/$media/$lost"),
            ),
            Row(
                "a media type without a property of the range that covered it",
                answers(""""200":{"content":{"application/*":$holding}}"""),
                answers(""""200":{"content":{"application/*":$holding,"application/json":$lacking}}"""),
                listOf("B $at/responses/200/content/application~1*/$lost"),
            ),
            Row(
                "a media type with parameters without a property of the plain one that covered it",
                answers(""""200":{"content":{"application/json":$holding}}"""),
                answers(""""200":{"content":{"application/json":$holding,"application/json;v=2":$lacking}}"""),
                listOf("B $at/responses/200/$media/$lost"),
            ),
            Row(
                "a path without a property of the template that covered it",
                templated("/u/{id}/p/{p}"),
                templated("/u/{id}/p/{p}", concrete("/u/{id}/p/latest", lacking)),
                listOf("B /paths/~1u~1{id}~1p~1{p}/get/responses/200/$media/$lost"),
            ),
            Row(
                "a path without the servers of the template that covered it",
                templated("/u/{id}", members = """"servers":[{"url":"/x"}],"""),
                templated("/u/{id}", concrete("/u/me", holding), """"servers":[{"url":"/x"}],"""),
                listOf("B /paths/~1u~1{id}/get/servers", "C /paths/~1u~1{id}/get/servers"),
            ),
            Row(
                "a path without the security of the template that covered it, held to that of the document",
                templated("/u/{id}", members = """"security":[],""") + ",$bearer",
                templated("/u/{id}", concrete("/u/me", holding), """"security":[],""") + ",$bearer",
                listOf("B /paths/~1u~1{id}/get/security"),
            ),
            Row(
                "a status without the media type of the range that covered it",
                answers(""""4XX":${content(holding)}"""),
                answers(""""4XX":${content(holding)},"404":{"content":{}}"""),
                listOf("B $at/responses/4XX/$media"),
            ),
            Row(
                "a removed status with a property that the range now covering it lacks",
                answers(""""404":${content(holding)}"""),
                answers(""""4XX":${content(lacking)}"""),
                listOf("B $at/responses/404/$media/$lost", "C $at/responses/4XX"),
            ),
        )

    private val classified =
        structure + parameters + bodies + responses + serverRows + securityRows + references + coveredRows + lostRows

    @TestFactory
    fun `a change is classified by what it does to a client of the baseline`(): List<DynamicTest> =
        classified.map { row ->
            dynamicTest(row.name) {
                val baseline = document(row.baseline, row.baselineVersion)
                val current = document(row.current, row.currentVersion)
                val changes = OpenApiComparison(baseline, current).compare()

                assertEquals(row.expected, changes.map { "${it.severity.name.first()} ${it.pointer}" })
                // What is reached by an `${'$'}id` or an anchor is listed as the reference to it, which is no JSON pointer.
                val pointers = changes.filter { it.pointer.startsWith("/") || it.pointer.startsWith("#/") }
                assertEquals(emptyList(), ReportedPointers.unresolved(baseline, current, pointers))
            }
        }

    @TestFactory
    fun `changes at places that no document has are listed apart`(): List<DynamicTest> =
        classified.map { row ->
            dynamicTest(row.name) {
                val baseline = document(row.baseline, row.baselineVersion)
                val current = document(row.current, row.currentVersion)
                val changes = OpenApiComparison(baseline, current).compare()
                val lost =
                    changes.flatMap { change ->
                        listOf("a", "b").map { Change(change.severity, "${change.pointer}/$it", change.message) }
                    }

                val reported = ReportedChanges.of(lost, baseline, current)

                assertEquals(reported.size, reported.map { it.listedAt to it.message }.toSet().size)
            }
        }

    @Test
    fun `a loss listed at the element that covered an added one names the added one`() {
        val baseline = document(answers(""""2XX":${content(holding)}"""))
        val current = document(answers(""""2XX":${content(holding)},"200":${content(lacking)}"""))

        val change = OpenApiComparison(baseline, current).compare().single()

        assertEquals("$at/responses/2XX/$media/$lost", change.pointer)
        assertContains(change.message, "for the added $at/responses/200: ")
        assertContains(change.message, "removed")
    }

    /** The lines of the report of a comparison, and the counts of all and of the breaking changes. */
    private fun report(
        baseline: JsonObject,
        current: JsonObject,
        directory: File,
    ): Triple<List<String>, Int, Int> {
        val file = directory.resolve("changes.txt")
        val changes = ReportedChanges.of(OpenApiComparison(baseline, current).compare(), baseline, current)
        ChangeReport.write(file, changes, baseline, current)
        val report = ComparisonReport.of(changes)
        return Triple(file.readLines().filter(String::isNotEmpty), report.total, report.totalBreaking)
    }

    @Test
    fun `changes in components that only one document has stay apart and in their class`(
        @TempDir directory: File,
    ) {
        fun posted(vararg schemas: String): String =
            schemas.withIndex().joinToString(",", """"paths":{""", "}") { (index, schema) ->
                """"/p$index":{"post":{"requestBody":{${json(schema)}},"responses":{"200":{"description":"ok"}}}}"""
            }

        fun limited(name: String): String = """{"${'$'}ref":"#/components/schemas/$name","maxLength":1}"""
        val union = """{"anyOf":[{"${'$'}ref":"#/components/schemas/E","enum":["a"]},{"type":"integer"}]}"""
        val shared = """"E":{"type":"string"},"T":$union,"U":$union"""
        val baseline = document(referring(posted(limited("T"), limited("U")), """"schemas":{$shared}"""))
        val added = """"Unused":{"type":"boolean","title":"n"},"X":${limited("T")},"Y":${limited("U")}"""
        val current =
            document(
                referring(
                    posted(ref("#/components/schemas/X"), ref("#/components/schemas/Y")),
                    """"schemas":{$shared,$added}""",
                ),
                "3.0.3",
            )

        val (lines, total, breaking) = report(baseline, current, directory)

        assertEquals(8 to 6, total to breaking)
        assertEquals(emptyList(), lines.filter { it.startsWith("#/components/schemas:") || it.endsWith("change at #/components/schemas") })
        val notCompared = lines.dropWhile { !it.startsWith("Not compared") }.takeWhile { !it.startsWith("Compatible") }
        assertEquals(1, notCompared.count { it.startsWith("/components/schemas/Unused: differs, not judged") })
    }

    @Test
    fun `a loss behind a reference of the element that covered an added one names the added one`() {
        val schemas =
            """"schemas":{"S":{"type":"object","properties":{"q":{"type":"string"}}},"T":{"type":"object"}}"""
        val range = """"2XX":{${json(ref("#/components/schemas/S"))}}"""
        val baseline = document(referring(answers(range), schemas))
        val current = document(referring(answers("""$range,"200":{${json(ref("#/components/schemas/T"))}}"""), schemas))

        val change = OpenApiComparison(baseline, current).compare().single()

        assertEquals("#/components/schemas/S/properties/q", change.pointer)
        assertEquals("for the added $at/responses/200: the property was removed", change.message)
    }

    @Test
    fun `a loss in the shared schema itself is listed once without naming the added element`() {
        fun schemas(properties: String): String = """"schemas":{"S":{"type":"object"$properties}}"""
        val range = """"2XX":{${json(ref("#/components/schemas/S"))}}"""
        val baseline = document(referring(answers(range), schemas(""","properties":{"q":{"type":"string"}}""")))
        val current = document(referring(answers("""$range,"200":{${json(ref("#/components/schemas/S"))}}"""), schemas("")))

        val change = OpenApiComparison(baseline, current).compare().single()

        assertEquals("#/components/schemas/S/properties/q: the property was removed", "${change.pointer}: ${change.message}")
    }

    private val requested = "$at/requestBody/$media/schema"
    private val unjudged = "differs, not judged at this place; see the other lines for an effect on a client"

    private fun item(
        place: String,
        schema: String,
    ): String = body(json("""{"${'$'}ref":"#/$place/I"}""")) + "," + schema

    private fun encoding(description: String): String =
        body(""""content":{"multipart/form-data":{"encoding":{"f":{"headers":{"X":{"description":"$description"}}}}}}""")

    private fun callback(description: String): String = get("""{"callbacks":{"c":{"/x":{"post":{"description":"$description"}}}}}""")

    private fun variable(description: String): String =
        """"servers":[{"url":"/{v}","variables":{"v":{"default":"a","description":"$description"}}}]"""

    /** Their [Row.expected] is the report without its empty lines. */
    private val reports =
        listOf(
            Row(
                "a description in a keyword that is not understood",
                item("components/schemas", """"components":{"schemas":{"I":{"prefixItems":[{"description":"a"}]}}}"""),
                item("components/schemas", """"components":{"schemas":{"I":{"prefixItems":[{"description":"b"}]}}}"""),
                listOf(
                    "Breaking (2)",
                    "#/components/schemas/I/prefixItems: 'prefixItems' changed and cannot be classified",
                    "/components/schemas/I/prefixItems/0/description: part of the change at #/components/schemas/I/prefixItems",
                    "Not compared (0)",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a description in such a keyword of a nullable schema",
                body(json("""{"anyOf":[{"prefixItems":[{"description":"a"}]},{"type":"null"}]}""")),
                body(json("""{"anyOf":[{"prefixItems":[{"description":"b"}]},{"type":"null"}]}""")),
                listOf(
                    "Breaking (2)",
                    "$requested/anyOf/0/prefixItems: 'prefixItems' changed and cannot be classified",
                    "$requested/anyOf/0/prefixItems/0/description: part of the change at $requested/anyOf/0/prefixItems",
                    "Not compared (0)",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a description in an encoding",
                encoding("a"),
                encoding("b"),
                listOf(
                    "Breaking (2)",
                    "$at/requestBody/content/multipart~1form-data/encoding: 'encoding' changed and cannot be classified",
                    "$at/requestBody/content/multipart~1form-data/encoding/f/headers/X/description: " +
                        "part of the change at $at/requestBody/content/multipart~1form-data/encoding",
                    "Not compared (0)",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a description in a callback",
                callback("a"),
                callback("b"),
                listOf(
                    "Breaking (0)",
                    "Not compared (2)",
                    "$at/callbacks: changed, not compared",
                    "$at/callbacks/c/~1x/post/description: part of the change at $at/callbacks",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a description of a server variable",
                variable("a"),
                variable("b"),
                listOf(
                    "Breaking (0)",
                    "Not compared (2)",
                    "/servers/0/variables: changed, not compared",
                    "/servers/0/variables/v/description: part of the change at /servers/0/variables",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a schema in an extension",
                item("x-schemas", """"x-schemas":{"I":{"const":"a"}}"""),
                item("x-schemas", """"x-schemas":{"I":{"const":"b"}}"""),
                listOf(
                    "Breaking (1)",
                    """#/x-schemas/I/const: the enum value "a" was removed""",
                    "Not compared (0)",
                    "Compatible (1)",
                    """#/x-schemas/I/const: the enum value "b" was added""",
                ),
            ),
            Row(
                "a description next to a tightened bound",
                body(json("""{"minimum":1,"description":"a"}""")),
                body(json("""{"minimum":2,"description":"b"}""")),
                listOf(
                    "Breaking (2)",
                    "$requested: the lower bound was tightened",
                    "$requested/minimum: part of the change at $requested",
                    "Not compared (0)",
                    "Compatible (1)",
                    "$requested/description: differs, without a meaning for a client",
                ),
            ),
            Row(
                "a property that became required inline",
                body(json("""{"properties":{"y":{}}}""")),
                body(json("""{"properties":{"y":{}},"required":["y"]}""")),
                listOf(
                    "Breaking (1)",
                    "$requested/properties/y: the property became required",
                    "Not compared (1)",
                    "$requested/required: $unjudged",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a property that became required in an allOf branch",
                body(json("""{"allOf":[{"type":"object"},{"properties":{"y":{}}}]}""")),
                body(json("""{"allOf":[{"type":"object"},{"properties":{"y":{}},"required":["y"]}]}""")),
                listOf(
                    "Breaking (1)",
                    "$requested/allOf/1/properties/y: the property became required",
                    "Not compared (1)",
                    "$requested/allOf/1/required: $unjudged",
                    "Compatible (0)",
                ),
            ),
        )

    private fun ref(target: String): String = """{"${'$'}ref":"$target"}"""

    private val tightened = "the 'maxLength' limit was tightened"
    private val meaningless = "differs, without a meaning for a client"
    private val notFollowed = "the documents differ and hold a reference that is not followed"
    private val texts = "a" to "b"
    private val lengths = "9" to "3"

    /** The same document with each of the [values] in it. */
    private fun changed(
        name: String,
        values: Pair<String, String>,
        expected: List<String>,
        members: (String) -> String,
    ): Row = Row(name, members(values.first), members(values.second), expected)

    /** A report of nothing but a difference at [pointer] that has no meaning for a client. */
    private fun compatible(pointer: String): List<String> =
        listOf("Breaking (0)", "Not compared (0)", "Compatible (1)", "$pointer: $meaningless")

    /** A report of a breaking [change] and of a difference at [pointer] that is not judged there. */
    private fun opened(
        change: String,
        pointer: String,
    ): List<String> = listOf("Breaking (1)", change, "Not compared (1)", "$pointer: $unjudged", "Compatible (0)")

    /** A report of nothing but a [change] that is not compared and of a difference at [pointer] that is part of it. */
    private fun notCompared(
        change: String,
        pointer: String,
    ): List<String> =
        listOf(
            "Breaking (0)",
            "Not compared (2)",
            "$change: changed, not compared",
            "$pointer: part of the change at $change",
            "Compatible (0)",
        )

    /** A report of the reference to [target] at [pointer] that is not followed and of a difference at [other]. */
    private fun unfollowed(
        pointer: String,
        target: String,
        other: String,
    ): List<String> =
        listOf(
            "Breaking (1)",
            "$pointer: $notFollowed, to '$target', so the change cannot be classified",
            "Not compared (1)",
            "$other: differs, not compared, as the reference to '$target' is not followed",
            "Compatible (0)",
        )

    private val oneSided =
        listOf(
            "Breaking (3)",
            "$requested: $tightened",
            "$requested/${'$'}ref: part of the change at $requested",
            "$requested/maxLength: part of the change at $requested",
            "Not compared (1)",
            "/x-s/I/maxLength: $unjudged",
            "Compatible (0)",
        )

    private val leaf = "#/x-s/Leaf"

    /** The targets that the comparison reads through a reference as it reads them at their place. */
    private val known =
        listOf(
            changed("a description of a component schema", texts, compatible("/components/schemas/I/description")) {
                item("components/schemas", """"components":{"schemas":{"I":{"description":"$it"}}}""")
            },
            changed("a description of a component parameter", texts, compatible("/components/parameters/I/description")) {
                get("""{"parameters":[${ref("#/components/parameters/I")}]}""") +
                    ""","components":{"parameters":{"I":{$query,"description":"$it"}}}"""
            },
            changed("a description of a component request body", texts, compatible("/components/requestBodies/I/description")) {
                get("""{"requestBody":${ref("#/components/requestBodies/I")}}""") +
                    ""","components":{"requestBodies":{"I":{"description":"$it","content":{}}}}"""
            },
            changed("a description of a component response", texts, compatible("/components/responses/I/description")) {
                ok(ref("#/components/responses/I")) + ""","components":{"responses":{"I":{"description":"$it"}}}"""
            },
            changed("a description in a component path item", texts, compatible("/components/pathItems/I/get/description")) {
                """"paths":{"/a":${ref("#/components/pathItems/I")}},"components":{"pathItems":{"I":{"get":{"description":"$it"}}}}"""
            },
            changed("a description of a security scheme", texts, compatible("/components/securitySchemes/k/description")) {
                get("""{"security":[{"k":[]}]}""") +
                    ""","components":{"securitySchemes":{"k":{"type":"http","scheme":"basic","description":"$it"}}}"""
            },
            changed("a description of a schema behind another one", texts, compatible("/components/schemas/J/description")) {
                val other = ref("#/components/schemas/J")
                item("components/schemas", """"components":{"schemas":{"I":$other,"J":{"description":"$it"}}}""")
            },
            changed("a description of a schema that refers to itself", texts, compatible("/components/schemas/I/description")) {
                val next = ref("#/components/schemas/I")
                item("components/schemas", """"components":{"schemas":{"I":{"description":"$it","properties":{"next":$next}}}}""")
            },
            changed("a version beside a reference to another document", "1" to "2", compatible("/info/version")) {
                """"info":{"title":"t","version":"$it"},"components":{"schemas":{"A":${ref("x.json")}}}"""
            },
            changed("a title beside a reference by an anchor", texts, compatible("/info/title")) {
                body(json(ref("#Key"))) +
                    ""","info":{"title":"$it","version":"1"},"components":{"schemas":{"K":{"${'$'}anchor":"Key"}}}"""
            },
            changed("a title beside a reference by an id", texts, compatible("/info/title")) {
                val id = "https://a.invalid/k"
                body(json(ref(id))) + ""","info":{"title":"$it","version":"1"},"components":{"schemas":{"K":{"${'$'}id":"$id"}}}"""
            },
            changed(
                "a description of a schema that is referred to by its anchor",
                texts,
                compatible("/components/schemas/K/description"),
            ) {
                body(json(ref("#Key"))) + ""","components":{"schemas":{"K":{"${'$'}anchor":"Key","description":"$it"}}}"""
            },
        )

    /** A component referred to only below a keyword that the comparison does not model, which it reads as a schema. */
    private val unmodelled =
        ref("#/components/schemas/J").let { other ->
            listOf(
                "not" to """{"not":$other}""",
                "if" to """{"if":$other}""",
                "then" to """{"then":$other}""",
                "else" to """{"else":$other}""",
                "prefixItems" to """{"prefixItems":[$other]}""",
                "\$defs" to """{"${'$'}defs":{"d":$other}}""",
                "an object below not" to """{"not":{"items":$other}}""",
                "an array below not" to """{"not":{"allOf":[$other]}}""",
                "a map below not" to """{"not":{"properties":{"p":$other}}}""",
            ).map { (keyword, schema) ->
                changed(
                    "a description of a schema that is referred to below $keyword",
                    texts,
                    compatible("/components/schemas/J/description"),
                ) { item("components/schemas", """"components":{"schemas":{"I":$schema,"J":{"description":"$it"}}}""") }
            }
        }

    /** The targets in a member that the comparison skips at its place. */
    private val skipped =
        listOf(
            changed(
                "a parameter in an extension",
                "false" to "true",
                opened("$at/parameters/0/required: became required", "/x-params/P/required"),
            ) { get("""{"parameters":[${ref("#/x-params/P")}]}""") + ""","x-params":{"P":{$query,"required":$it}}""" },
            changed(
                "a response in an extension",
                "string" to "integer",
                opened(
                    "$at/responses/200/$media/schema/type: the type changed from [string] to [integer]",
                    "/x-res/R/$media/schema/type",
                ),
            ) { ok(ref("#/x-res/R")) + ""","x-res":{"R":{${json("""{"type":"$it"}""")}}}""" },
            changed(
                "a request body in an extension",
                lengths,
                opened("$requested: $tightened", "/x-rb/B/$media/schema/maxLength"),
            ) { get("""{"requestBody":${ref("#/x-rb/B")}}""") + ""","x-rb":{"B":{${json("""{"maxLength":$it}""")}}}""" },
            changed(
                "a request body in an extension of the components",
                lengths,
                opened("$requested: $tightened", "/components/x-b/B/$media/schema/maxLength"),
            ) {
                get("""{"requestBody":${ref("#/components/x-b/B")}}""") +
                    ""","components":{"x-b":{"B":{${json("""{"maxLength":$it}""")}}}}"""
            },
            Row(
                "a schema in an extension that only the generated document refers to",
                body(json("""{"maxLength":9}""")) + ""","x-s":{"I":{"maxLength":9}}""",
                item("x-s", """"x-s":{"I":{"maxLength":3}}"""),
                oneSided,
            ),
            Row(
                "a schema in an extension that only the baseline refers to",
                item("x-s", """"x-s":{"I":{"maxLength":9}}"""),
                body(json("""{"maxLength":3}""")) + ""","x-s":{"I":{"maxLength":3}}""",
                oneSided,
            ),
            changed(
                "a description of a schema in an extension that refers to itself",
                texts,
                listOf("Breaking (0)", "Not compared (1)", "/x-s/I/description: $unjudged", "Compatible (0)"),
            ) { item("x-s", """"x-s":{"I":{"description":"$it","properties":{"next":${ref("#/x-s/I")}}}}""") },
            changed(
                "a component schema that only refers into an extension",
                lengths,
                opened("#/components/schemas/I: $tightened", "/x-s/Leaf/maxLength"),
            ) { item("components/schemas", """"components":{"schemas":{"I":${ref(leaf)}}},"x-s":{"Leaf":{"maxLength":$it}}""") },
            changed(
                "a component schema that only refers into a default",
                lengths,
                opened("#/components/schemas/I: $tightened", "/components/schemas/H/default/maxLength"),
            ) {
                val default = ref("#/components/schemas/H/default")
                item("components/schemas", """"components":{"schemas":{"I":$default,"H":{"default":{"maxLength":$it}}}}""")
            },
            changed(
                "the items of a component schema that only refers into an extension",
                lengths,
                opened("#/components/schemas/I: $tightened", "/x-s/Leaf/maxLength"),
            ) {
                body(json("""{"items":${ref("#/components/schemas/I")}}""")) +
                    ""","components":{"schemas":{"I":${ref(leaf)}}},"x-s":{"Leaf":{"maxLength":$it}}"""
            },
            changed(
                "two component schemas in a row that only refer into an extension",
                lengths,
                opened("#/components/schemas/I: $tightened", "/x-s/Leaf/maxLength"),
            ) {
                val schemas = """"I":${ref("#/components/schemas/J")},"J":${ref(leaf)}"""
                item("components/schemas", """"components":{"schemas":{$schemas}},"x-s":{"Leaf":{"maxLength":$it}}""")
            },
            Row(
                "an added target in an extension that a parameter of a removed path refers to",
                """"paths":{"/b":{"get":{"parameters":[${ref("#/x-params/Gone")}]}}},"x-params":{}""",
                """"paths":{},"x-params":{"Gone":{$query}}""",
                opened("/paths/~1b: path removed", "/x-params/Gone"),
            ),
            changed(
                "a schema in the info behind a reference by its anchor",
                lengths,
                opened("#C: $tightened", "/info/contact/maxLength"),
            ) {
                body(json(ref("#C"))) + ""","info":{"title":"t","version":"1","contact":{"${'$'}anchor":"C","maxLength":$it}}"""
            },
            changed(
                "a schema in the info that has the id of a component schema",
                lengths,
                listOf(
                    "Breaking (1)",
                    "https://a.invalid/s#: $tightened",
                    "Not compared (2)",
                    "/components/schemas/S/maxLength: $unjudged",
                    "/info/contact/maxLength: $unjudged",
                    "Compatible (0)",
                ),
            ) {
                val id = "https://a.invalid/s"
                val schema = """{"${'$'}id":"$id","maxLength":$it}"""
                body(json(ref(id))) +
                    ""","info":{"title":"t","version":"1","contact":$schema},"components":{"schemas":{"S":$schema}}"""
            },
        )

    /** The targets of references that the comparison does not follow, or follows as another kind of object. */
    private val unread =
        listOf(
            changed(
                "a description of a schema outside the components",
                texts,
                notCompared("/definitions", "/definitions/I/description"),
            ) { item("definitions", """"definitions":{"I":{"description":"$it"}}""") },
            changed(
                "a description of a schema in an unknown section of the components",
                texts,
                listOf("Breaking (0)", "Not compared (1)", "/components/foo/I/description: $unjudged", "Compatible (0)"),
            ) { item("components/foo", """"components":{"foo":{"I":{"description":"$it"}}}""") },
            changed(
                "a description of a component schema that only a callback refers to",
                texts,
                notCompared("#/components/schemas/I", "/components/schemas/I/description"),
            ) {
                val post = """{"requestBody":{${json(ref("#/components/schemas/I"))}}}"""
                get("""{"callbacks":{"c":{"/x":{"post":$post}}}}""") + ""","components":{"schemas":{"I":{"description":"$it"}}}"""
            },
            changed(
                "a description of a component schema that a request body and a header refer to",
                texts,
                notCompared("#/components/schemas/I", "/components/schemas/I/description"),
            ) {
                val schema = ref("#/components/schemas/I")
                get("""{"requestBody":{${json(schema)}},"responses":{"200":{"headers":{"h":{"schema":$schema}}}}}""") +
                    ""","components":{"schemas":{"I":{"description":"$it"}}}"""
            },
            changed(
                "a description of a component schema behind one that is referred to as a parameter",
                texts,
                notCompared("#/components/schemas/J", "/components/schemas/J/description"),
            ) {
                val schemas = """"I":{$query,"items":${ref("#/components/schemas/J")}},"J":{"description":"$it"}"""
                get("""{"parameters":[${ref("#/components/schemas/I")}]}""") + ""","components":{"schemas":{$schemas}}"""
            },
            changed(
                "a description beside a reference to another document",
                texts,
                unfollowed("/components/schemas/A/${'$'}ref", "x.json", "/components/schemas/B/description"),
            ) { """"components":{"schemas":{"A":${ref("x.json")},"B":{"description":"$it"}}}""" },
            changed(
                "a contact beside a reference to another document",
                texts,
                unfollowed("/components/schemas/A/${'$'}ref", "x.json", "/info/contact/name"),
            ) { """"info":{"contact":{"name":"$it"}},"components":{"schemas":{"A":${ref("x.json")}}}""" },
            changed(
                "a schema in the info behind a dynamic reference",
                lengths,
                unfollowed("$requested/${'$'}dynamicRef", "#/info/x-s/Leaf", "/info/x-s/Leaf/maxLength"),
            ) { body(json("""{"${'$'}dynamicRef":"#/info/x-s/Leaf"}""")) + ""","info":{"x-s":{"Leaf":{"maxLength":$it}}}""" },
            changed(
                "a schema in the info behind the mapping of a discriminator",
                lengths,
                unfollowed("$requested/discriminator", "#/info/x-s/Leaf", "/info/x-s/Leaf/maxLength"),
            ) { body(json(mapped)) + ""","info":{"x-s":{"Leaf":{"maxLength":$it}}}""" },
        )

    /** The comparison gives the change twice, as breaking for the request and as compatible for the response. */
    private val twice =
        listOf(
            changed(
                "a tightened component schema of a request and a response",
                lengths,
                listOf(
                    "Breaking (2)",
                    "#/components/schemas/I: $tightened",
                    "/components/schemas/I/maxLength: part of the change at #/components/schemas/I",
                    "Not compared (0)",
                    "Compatible (0)",
                ),
            ) {
                val content = json(ref("#/components/schemas/I"))
                get("""{"requestBody":{$content},"responses":{"200":{$content}}}""") +
                    ""","components":{"schemas":{"I":{"maxLength":$it}}}"""
            },
        )

    private val values = """"a"""" to """"a","b""""
    private val added = """the enum value "b" was added"""
    private val shared = "#/components/schemas/B"
    private val original = "#/components/schemas/Item"
    private val alias = "#/components/schemas/Alias"
    private val returned = "$at/responses/200/$media/schema"

    /** A request body of the schema [sent] and a response of the schema [answered], beside the component [schemas]. */
    private fun exchanged(
        sent: String,
        answered: String,
        schemas: String = "",
    ): String =
        get("""{"requestBody":{${json(sent)}},"responses":{"200":{${json(answered)}}}}""") +
            ""","components":{"schemas":{$schemas}}"""

    /** A report of nothing but a breaking [change] and the [parts] of it. */
    private fun once(
        change: String,
        vararg parts: String,
    ): List<String> =
        listOf("Breaking (${1 + parts.size})", change) +
            parts.map { "$it: part of the change at ${change.substringBefore(": ")}" } +
            listOf("Not compared (0)", "Compatible (0)")

    /**
     * The comparison finds the change in two ways. Where they are two ways to one schema, a request that it widens and a
     * response that it breaks, it is one change, which is breaking; two operations that use one parameter are two.
     */
    private val ways =
        listOf(
            changed("an enum value added to a schema with a reference that is percent-encoded", values, once("$shared/enum: $added")) {
                exchanged(ref(shared), ref("#/components/schemas/%42"), """"B":{"enum":[$it]}""")
            },
            changed("an enum value added to a schema with a reference by its id", values, once("$shared/enum: $added")) {
                exchanged(ref(shared), ref("https://a.invalid/b"), """"B":{"${'$'}id":"https://a.invalid/b","enum":[$it]}""")
            },
            changed("an enum value added to a schema with a reference by its anchor", values, once("$shared/enum: $added")) {
                exchanged(ref(shared), ref("#Bee"), """"B":{"${'$'}anchor":"Bee","enum":[$it]}""")
            },
            changed("an enum value added to the schema of a request that a response refers to", values, once("#$requested/enum: $added")) {
                exchanged("""{"enum":[$it]}""", ref("#$requested"))
            },
            changed("an enum value added to the schema of a response that a request refers to", values, once("$returned/enum: $added")) {
                exchanged(ref("#$returned"), """{"enum":[$it]}""")
            },
            changed(
                "a tightened schema that a request refers to through one that only refers on",
                lengths,
                once("$original: $tightened", "/components/schemas/Item/maxLength"),
            ) { exchanged(ref(alias), ref(original), """"Item":{"maxLength":$it},"Alias":${ref(original)}""") },
            changed(
                "a tightened property of a schema that a request refers to through an allOf of it alone",
                lengths,
                once("$original/properties/p: $tightened", "/components/schemas/Item/properties/p/maxLength"),
            ) {
                val schemas = """"Item":{"properties":{"p":{"maxLength":$it}}},"Alias":{"allOf":[${ref(original)}]}"""
                exchanged(ref(alias), ref(original), schemas)
            },
            changed(
                "a parameter that two operations share made required",
                "false" to "true",
                listOf(
                    "Breaking (2)",
                    "$at/parameters/0/required: became required",
                    "/paths/~1b/get/parameters/0/required: became required",
                    "Not compared (1)",
                    "/components/parameters/P/required: $unjudged",
                    "Compatible (0)",
                ),
            ) {
                val operation = """{"get":{"parameters":[${ref("#/components/parameters/P")}]}}"""
                """"paths":{"/a":$operation,"/b":$operation},"components":{"parameters":{"P":{$query,"required":$it}}}"""
            },
            changed(
                "an enum value added to a media type that a request and a response share",
                values,
                listOf(
                    "Breaking (1)",
                    "$returned/enum: $added",
                    "Not compared (1)",
                    "/components/mediaTypes/M/schema/enum: $unjudged",
                    "Compatible (0)",
                ),
            ) {
                val content = """"content":{"application/json":{"${'$'}ref":"#/components/mediaTypes/M"}}"""
                get("""{"requestBody":{$content},"responses":{"200":{$content}}}""") +
                    ""","components":{"mediaTypes":{"M":{"schema":{"enum":[$it]}}}}"""
            }.copy(baselineVersion = "3.2.0", currentVersion = "3.2.0"),
            changed(
                "a property added to a schema that one of its uses closes",
                "" to ""","b":{}""",
                once(
                    "$shared/properties/b: the property was added; cannot be classified, as another keyword of a schema " +
                        "around it can apply to the same values",
                ),
            ) {
                val closed = """{"allOf":[${ref(shared)}],"unevaluatedProperties":false}"""
                exchanged(ref(shared), closed, """"B":{"properties":{"a":{}$it}}""")
            },
        )

    private val elsewhere = "https://api.invalid/o.json#/paths/~1x/get"
    private val reached = "not compared, as a reference that the comparison does not read leads here"

    /** An operation whose response has a link to the operation at [target], beside more [responses] and [paths]. */
    private fun linked(
        target: String,
        responses: String = "",
        paths: String = "",
    ): String = """"paths":{"/a":{"get":{"responses":{"200":{"links":{"l":{"operationRef":"$target"}}}$responses}}}$paths}"""

    /** A component with a link below a keyword that the comparison does not model. */
    private val linkBelowNot = ""","components":{"schemas":{"N":{"not":{"links":{"l":{"operationRef":"#$at"}}}}}}"""

    /** The comparison calls the change compatible where it reads it, and something that it does not read leads there. */
    private val beside =
        listOf(
            changed(
                "an enum value added to a component schema that a callback uses too",
                values,
                listOf(
                    "Breaking (0)",
                    "Not compared (2)",
                    "$shared: changed, not compared",
                    "$shared/enum: $added; $reached",
                    "Compatible (0)",
                ),
            ) {
                val content = json(ref(shared))
                get("""{"requestBody":{$content},"callbacks":{"c":{"/x":{"post":{"requestBody":{$content}}}}}}""") +
                    ""","components":{"schemas":{"B":{"enum":[$it]}}}"""
            },
            changed(
                "a parameter of an operation in an extension that a link refers to",
                "false" to "true",
                listOf("Breaking (0)", "Not compared (1)", "/x-ops/~1x/get/parameters/0/required: $unjudged", "Compatible (0)"),
            ) { linked("#/x-ops/~1x/get") + ""","x-ops":{"/x":{"get":{"parameters":[{$query,"required":$it}]}}}""" },
            Row(
                "a response added to an operation that a link refers to",
                linked("#$at"),
                linked("#$at", responses = ""","404":{}"""),
                listOf("Breaking (0)", "Not compared (1)", "$at/responses/404: response added; $reached", "Compatible (0)"),
            ),
            Row(
                "a response added to an operation that a link below not refers to",
                linked("#$at") + linkBelowNot,
                linked("#$at", responses = ""","404":{}""") + linkBelowNot,
                listOf("Breaking (0)", "Not compared (1)", "$at/responses/404: response added; $reached", "Compatible (0)"),
            ),
            changed(
                "a limit loosened in a component schema that a changed not refers to too",
                "1" to "2",
                listOf(
                    "Breaking (2)",
                    "#/components/schemas/K/not: 'not' changed and cannot be classified",
                    "/components/schemas/K/not/minLength: part of the change at #/components/schemas/K/not",
                    "Not compared (2)",
                    "#/components/schemas/J: the 'maxLength' limit was loosened; $reached",
                    "/components/schemas/J/maxLength: part of the change at #/components/schemas/J",
                    "Compatible (0)",
                ),
            ) {
                val j = ref("#/components/schemas/J")
                val limit = if (it == "1") 3 else 9
                body(json("""{"properties":{"j":$j,"k":${ref("#/components/schemas/K")}}}""")) +
                    ""","components":{"schemas":{"J":{"maxLength":$limit},"K":{"not":{"allOf":[$j],"minLength":$it}}}}"""
            },
            Row(
                "a path added beside a link to an operation of another document",
                linked(elsewhere),
                linked(elsewhere, paths = ""","/b":{}"""),
                listOf(
                    "Breaking (0)",
                    "Not compared (1)",
                    "/paths/~1b: path added; not compared, as the reference to '$elsewhere' is not followed",
                    "Compatible (0)",
                ),
            ),
            Row(
                "a path added beside a reference to another document",
                """"paths":{},"components":{"schemas":{"A":${ref("x.json")}}}""",
                path("{}") + ""","components":{"schemas":{"A":${ref("x.json")}}}""",
                listOf(
                    "Breaking (1)",
                    "/components/schemas/A/${'$'}ref: $notFollowed, to 'x.json', so the change cannot be classified",
                    "Not compared (1)",
                    "/paths/~1a: path added; not compared, as the reference to 'x.json' is not followed",
                    "Compatible (0)",
                ),
            ),
        )

    @TestFactory
    fun `the report lists no difference as compatible that can fail the check`(
        @TempDir directory: File,
    ): List<DynamicTest> =
        (reports + known + unmodelled + skipped + unread + twice + ways + beside).map { row ->
            dynamicTest(row.name) {
                val baseline = document(row.baseline, row.baselineVersion)
                val current = document(row.current, row.currentVersion)
                val report = directory.resolve("changes.txt")
                val changes = ReportedChanges.of(OpenApiComparison(baseline, current).compare(), baseline, current)

                ChangeReport.write(report, changes, baseline, current)

                assertEquals(row.expected, report.readLines().filter(String::isNotEmpty))
            }
        }

    private val dots = "a/../".repeat(401) + "b"

    /** A schema with an `$id` of [idLength] characters around 20,000 times the [child]. */
    private fun identifying(
        idLength: Int,
        child: String,
    ): JsonObject {
        val id = "https://a.invalid/".padEnd(idLength - 2, 'a') + "/x"
        val children = List(20_000) { child }.joinToString(",")
        return document(""""components":{"schemas":{"A":{"${'$'}id":"$id","allOf":[$children]}}}""")
    }

    @TestFactory
    fun `ids that would multiply the size of the document fail`(): List<DynamicTest> =
        listOf(
            Triple("a long id", identifying(2001, "{}"), "longer than 2000 characters"),
            // Resolving these takes quadratic time, although the result is short.
            Triple("an id of many dot segments", identifying(100, """{"${'$'}id":"$dots"}"""), "longer than 2000 characters"),
            Triple("a reference of many dot segments", identifying(100, """{"${'$'}ref":"$dots"}"""), "longer than 2000 characters"),
            Triple("many references", identifying(2000, """{"${'$'}ref":"#a"}"""), "add more than 33554432 characters"),
            Triple("many ids", identifying(2000, """{"${'$'}id":"b"}"""), "add more than 33554432 characters"),
        ).map { (name, baseline, reason) ->
            dynamicTest(name) {
                val failure = assertFailsWith<DocumentException> { OpenApiComparison(baseline, document(""""paths":{}""")).compare() }

                assertContains(failure.message.orEmpty(), "in the baseline document")
                assertContains(failure.message.orEmpty(), reason)
            }
        }

    @Test
    fun `a part of the wrong shape fails instead of reading as absent`() {
        val comparison = OpenApiComparison(document(""""paths":[]"""), document(""""paths":{}"""))

        val failure = assertFailsWith<DocumentException> { comparison.compare() }

        assertContains(failure.message.orEmpty(), "'/paths' in the baseline document is not an object")
    }

    @Test
    fun `a report over its size limit says how many differences are missing`(
        @TempDir directory: File,
    ) {
        val report = directory.resolve("changes.txt")
        val changes = listOf("/a", "/b", "/c").map { Change(ChangeSeverity.BREAKING, it, "x") }

        // One line, `/a: x`, has 6 bytes.
        ChangeReport.write(report, changes, JsonObject(emptyMap()), JsonObject(emptyMap()), maxBytes = 6)

        assertEquals(
            "Breaking (3)\n/a: x\n\nNot compared (0)\n\nCompatible (0)\nand 2 more differences not listed here\n",
            report.readText(),
        )
    }
}
