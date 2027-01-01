package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int

/** Changes of one schema object, named by what they do to it, and schemas to make them in. */
internal object SchemaMutations {
    /** [change] gives `null` where it does not apply. [keyword] is what it changes; `null` for the schema as a whole. */
    class Mutation(
        val name: String,
        val keyword: String?,
        val change: (JsonObject) -> JsonObject?,
    )

    private val annotations =
        mapOf(
            "title" to "\"a\"",
            "description" to "\"another\"",
            "default" to "\"a\"",
            "example" to "\"a\"",
            "examples" to "[\"a\"]",
            "deprecated" to "true",
            "externalDocs" to """{"url":"https://a.invalid"}""",
            "x-a" to "1",
        )

    /** Changes of what does not restrict a value. */
    val ANNOTATIONS: Set<String> = annotations.keys.mapTo(LinkedHashSet()) { "annotate $it" }

    /** Other ways to write the same. */
    val REWRITES: Set<String> =
        setOf("wrap in one allOf", "wrap in one anyOf", "wrap in one oneOf", "reorder required", "reorder enum", "repeat null by anyOf")

    /** What the references of [keywords] lead to. */
    val TARGETS: Map<String, JsonElement> =
        mapOf(
            "Owner" to json("""{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}"""),
            "Label" to json("""{"type":"string"}"""),
        )

    private const val NULL_30 = """{"type":"object","nullable":true,"enum":[null]}"""
    private const val NULL_31 = """{"type":"null"}"""

    /** A schema that accepts nothing but null. */
    fun nullOnly(version: String): String = if (version == "3.0") NULL_30 else NULL_31

    private val addable =
        mapOf(
            "type" to "\"string\"",
            "format" to "\"custom\"",
            "enum" to "[\"a\"]",
            "pattern" to "\"a\"",
            "multipleOf" to "3",
            "minimum" to "1",
            "maximum" to "5",
            "minLength" to "1",
            "maxLength" to "5",
            "minItems" to "1",
            "maxItems" to "5",
            "uniqueItems" to "true",
            "minProperties" to "1",
            "maxProperties" to "5",
            "required" to "[\"added\"]",
            "items" to """{"type":"string"}""",
            "additionalProperties" to "false",
            "oneOf" to """[{"type":"string"},{"type":"integer"}]""",
            "anyOf" to """[{"type":"string"},{"type":"integer"}]""",
            "allOf" to """[{"type":"string"},{"maxLength":5}]""",
            "discriminator" to """{"propertyName":"kind"}""",
            "not" to """{"type":"string"}""",
            "readOnly" to "true",
        )

    private val removable = addable.keys + listOf("\$ref", "const", "properties")

    /** A schema with the keywords that the golden documents lack, or have only where another one gets in the way. */
    fun keywords(version: String): String {
        val own =
            if (version == "3.0") {
                """"maybe":{"type":"string","nullable":true}"""
            } else {
                """"maybe":{"type":["string","null"]},"fixed":{"const":"a"},
                    "beside":{"${'$'}ref":"#/components/schemas/Owner","maxProperties":9}"""
            }
        return """{"type":"object","minProperties":2,"maxProperties":9,"required":["text","whole"],"properties":{
            "text":{"type":"string","minLength":2,"maxLength":9,"pattern":"^a"},
            "choice":{"type":"string","enum":["a","b"]},
            "whole":{"type":"integer","format":"int32","minimum":2,"maximum":9,"multipleOf":2},
            "decimal":{"type":"number"},
            "list":{"type":"array","minItems":2,"maxItems":9,"uniqueItems":true,"items":{"type":"string"}},
            "any":{"anyOf":[{"type":"string"},{"type":"integer"},{"type":"boolean"}]},
            "one":{"oneOf":[{"type":"string"},{"type":"integer"},{"type":"boolean"}]},
            "all":{"allOf":[{"type":"string"},{"maxLength":9},{"minLength":2}]},
            "parts":{"allOf":[{"${'$'}ref":"#/components/schemas/Owner"},
                {"type":"object","properties":{"size":{"type":"integer"}}},{"type":"object","maxProperties":9}]},
            "shapes":{"anyOf":[{"type":"object","properties":{"side":{"type":"integer"}}},
                {"type":"object","properties":{"radius":{"type":"integer"}}},{"type":"object","minProperties":2}]},
            "map":{"type":"object","additionalProperties":{"type":"string"}},
            "open":{"type":"object","additionalProperties":true},
            "closed":{"type":"object","properties":{"a":{"type":"string"}},"additionalProperties":false},
            "undeclared":{"type":"object","required":["ghost"]},
            "secret":{"type":"string","readOnly":true},
            "except":{"not":{"type":"integer"}},
            "free":{},
            "owner":{"${'$'}ref":"#/components/schemas/Owner"},
            "label":{"${'$'}ref":"#/components/schemas/Label"},
            $own}}"""
    }

    /** Whether [mutation] can change what a [branch] of a union with the branches [all] accepts. */
    fun changesUnion(
        mutation: Mutation,
        branch: JsonElement,
        all: List<JsonElement>,
    ): Boolean {
        val nullOnly = all.filter { it == json(NULL_30) || it == json(NULL_31) }
        return when {
            nullOnly.isEmpty() -> true

            // The value null is all it accepts, of whichever type it is said to be.
            branch in nullOnly -> mutation.keyword != "type" || (branch as JsonObject).size == 1

            // Null is accepted by the other branch already.
            else -> "null" !in mutation.name
        }
    }

    /** Component schemas whose `Item` has two parts, or a keyword that is not understood, for the same values. */
    fun entangled(version: String): List<String> {
        fun ref(name: String): String = """"${'$'}ref":"#/components/schemas/$name""""
        val left = """"P":{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
        val right = """"Q":{"type":"object","properties":{"id":{"type":"string"},"size":{"type":"integer"}}}"""
        val both = "$left,$right"
        val map = """{"type":"object","additionalProperties":{${ref("P")}}}"""
        val everywhere =
            listOf(
                """{"Item":{"allOf":[{${ref("P")}},{${ref("Q")}}]},$both}""",
                """{"Item":{"allOf":[{"items":{${ref("P")}}},{"items":{${ref("Q")}}}]},$both}""",
                """{"Item":{"allOf":[{"additionalProperties":{${ref("P")}}},{"additionalProperties":{${ref("Q")}}}]},$both}""",
                """{"Item":{"allOf":[{"properties":{"p":{${ref("P")}}}},{"properties":{"p":{${ref("Q")}}}}]},$both}""",
                """{"Item":{"allOf":[{"items":{"items":{${ref("P")}}}},{"items":{"items":{${ref("Q")}}}}]},$both}""",
            )
        // In OpenAPI 3.0 nothing beside a `$ref` counts.
        if (version == "3.0") return everywhere
        return everywhere +
            listOf(
                """{"Item":{${ref("L")},"items":{${ref("Q")}}},"L":{"type":"array","items":{${ref("P")}}},$both}""",
                """{"Item":{${ref("M")},"additionalProperties":{${ref("Q")}}},"M":$map,$both}""",
                """{"Item":{${ref("P")},"unevaluatedProperties":false},$left}""",
            )
    }

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun JsonObject.with(
        keyword: String,
        value: JsonElement,
    ): JsonObject = JsonObject(this + (keyword to value))

    private fun JsonObject.properties(): JsonObject = this["properties"] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.names(): List<String> = list("required").map { (it as JsonPrimitive).content }

    private fun JsonObject.list(keyword: String): List<JsonElement> = (this[keyword] as? JsonArray).orEmpty()

    private fun JsonObject.withProperty(
        name: String,
        schema: String,
    ): JsonObject = with("properties", JsonObject(properties() + (name to json(schema))))

    /** The types without null; empty when there is no `type`. */
    private fun JsonObject.types(): List<String> =
        (list("type") + listOfNotNull(this["type"] as? JsonPrimitive)).map { (it as JsonPrimitive).content } - "null"

    private fun JsonObject.isNullable(): Boolean = this["nullable"] == JsonPrimitive(true) || JsonPrimitive("null") in list("type")

    private fun JsonObject.withType(type: String): JsonObject {
        val isList = this["type"] is JsonArray
        return with("type", if (isList) JsonArray(listOf(JsonPrimitive(type), JsonPrimitive("null"))) else JsonPrimitive(type))
    }

    private fun retyped(schema: JsonObject): JsonObject? =
        schema.types().singleOrNull()?.let { schema.withType(if (it == "boolean") "string" else "boolean") }

    private fun reversed(
        schema: JsonObject,
        keyword: String,
    ): JsonObject? = schema.list(keyword).takeIf { it.size > 1 }?.let { schema.with(keyword, JsonArray(it.reversed())) }

    private fun removals(): List<Mutation> =
        removable.map { keyword ->
            Mutation("remove $keyword", keyword) { schema ->
                val isOpen = keyword == "additionalProperties" && schema[keyword] == JsonPrimitive(true)
                val saysNothing = schema[keyword] == JsonObject(emptyMap())
                schema.takeIf { keyword in it && !isOpen && !saysNothing }?.let { JsonObject(it - keyword) }
            }
        }

    private fun additions(version: String): List<Mutation> {
        val all = if (version == "3.0") addable else addable + ("const" to "\"a\"")
        return all.map { (keyword, value) ->
            Mutation("add $keyword", keyword) { schema ->
                // An enum of the one value that a const names already changes nothing.
                val isSaid = keyword in schema || (keyword == "enum" && "const" in schema)
                schema.takeIf { !isSaid && "\$ref" !in it }?.with(keyword, json(value))
            }
        } +
            Mutation("add a sibling of \$ref", "maxProperties") { schema ->
                schema.takeIf { "\$ref" in it && "maxProperties" !in it }?.with("maxProperties", json("5"))
            }
    }

    private fun limits(): List<Mutation> =
        listOf("minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties")
            .flatMap { keyword -> listOf(Triple("raise", keyword, 1), Triple("lower", keyword, -1)) }
            .map { (verb, keyword, by) ->
                Mutation("$verb $keyword", keyword) { schema ->
                    (schema[keyword] as? JsonPrimitive)?.let { schema.with(keyword, JsonPrimitive(it.int + by)) }
                }
            }

    private fun values(): List<Mutation> =
        listOf(
            Mutation("another type", "type", ::retyped),
            Mutation("integer to number", "type") { schema ->
                schema.takeIf { it.types() == listOf("integer") }?.withType("number")
            },
            Mutation("number to integer", "type") { schema ->
                schema.takeIf { it.types() == listOf("number") }?.withType("integer")
            },
            Mutation("another format", "format") { schema -> schema.takeIf { "format" in it }?.with("format", json("\"custom\"")) },
            Mutation("int32 to int64", "format") { schema ->
                schema.takeIf { it["format"] == JsonPrimitive("int32") }?.with("format", json("\"int64\""))
            },
            Mutation("drop an enum value", "enum") { schema ->
                schema.list("enum").takeIf { it.size > 1 }?.let { schema.with("enum", JsonArray(it.drop(1))) }
            },
            Mutation("add an enum value", "enum") { schema ->
                schema.list("enum").takeIf { it.isNotEmpty() }?.let { schema.with("enum", JsonArray(it + JsonPrimitive("added"))) }
            },
            Mutation("another pattern", "pattern") { schema -> schema.takeIf { "pattern" in it }?.with("pattern", json("\"b\"")) },
            Mutation("another const", "const") { schema -> schema.takeIf { "const" in it }?.with("const", json("\"b\"")) },
            Mutation("another not", "not") { schema -> schema.takeIf { "not" in it }?.with("not", json("""{"type":"number"}""")) },
        )

    private fun objects(): List<Mutation> =
        listOf(
            Mutation("remove a property", "properties") { schema ->
                val names = schema.properties().keys
                names.firstOrNull()?.let { schema.with("properties", JsonObject(schema.properties() - it)) }
            },
            Mutation("another type of a property", "properties") { schema ->
                schema
                    .properties()
                    .entries
                    .firstOrNull { (_, property) -> (property as JsonObject).types().size == 1 }
                    ?.let { (name, property) -> schema.withProperty(name, retyped(property as JsonObject).toString()) }
            },
            Mutation("add an optional property", "properties") { schema ->
                schema.takeIf { "additionalProperties" !in it && "\$ref" !in it }?.withProperty("added", """{"type":"string"}""")
            },
            Mutation("add a required property", "properties") { schema ->
                schema
                    .takeIf { "additionalProperties" !in it && "\$ref" !in it }
                    ?.withProperty("added", """{"type":"string"}""")
                    ?.with("required", JsonArray((schema.names() + "added").map(::JsonPrimitive)))
            },
            Mutation("declare a required property", "properties") { schema ->
                val name = schema.names().firstOrNull { it !in schema.properties() }
                name?.takeIf { "additionalProperties" !in schema }?.let { schema.withProperty(it, """{"type":"integer"}""") }
            },
            Mutation("add a property of another type to a map", "properties") { schema ->
                schema
                    .takeIf { (it["additionalProperties"] as? JsonObject)?.isNotEmpty() == true }
                    ?.withProperty("added", """{"enum":[true]}""")
            },
            Mutation("declare a property where any was allowed", "properties") { schema ->
                schema.takeIf { it["additionalProperties"] == JsonPrimitive(true) }?.withProperty("added", """{"type":"integer"}""")
            },
            Mutation("add a property to a closed object", "properties") { schema ->
                schema.takeIf { it["additionalProperties"] == JsonPrimitive(false) }?.withProperty("added", """{"type":"integer"}""")
            },
            Mutation("make a property optional", "required") { schema ->
                schema.names().takeIf { it.size > 1 }?.let { names ->
                    schema.with("required", JsonArray(names.drop(1).map(::JsonPrimitive)))
                }
            },
            Mutation("require a property", "required") { schema ->
                val optional = schema.properties().keys.firstOrNull { it !in schema.names() }
                optional?.let { name -> schema.with("required", JsonArray((schema.names() + name).map(::JsonPrimitive))) }
            },
        )

    private fun compositions(): List<Mutation> =
        listOf("oneOf" to "a oneOf", "anyOf" to "an anyOf", "allOf" to "an allOf").map { (keyword, name) ->
            Mutation("drop $name branch", keyword) { schema ->
                schema.list(keyword).takeIf { it.size > 2 }?.let { schema.with(keyword, JsonArray(it.drop(1))) }
            }
        } +
            listOf(
                Mutation("drop an allOf branch with a property", "allOf") { schema ->
                    val branches = schema.list("allOf")
                    val dropped = branches.lastOrNull { (it as JsonObject).properties().isNotEmpty() }
                    dropped?.takeIf { branches.size > 2 }?.let { schema.with("allOf", JsonArray(branches - it)) }
                },
                Mutation("add a property to an inline allOf branch", "allOf") { schema ->
                    val branches = schema.list("allOf")
                    val edited = branches.lastOrNull { (it as JsonObject).properties().isNotEmpty() } as JsonObject?
                    edited?.let { branch ->
                        val added = branch.withProperty("added", """{"type":"string"}""")
                        schema.with("allOf", JsonArray(branches.map { if (it == branch) added else it }))
                    }
                },
                Mutation("add a oneOf branch of another type", "oneOf") { schema -> withBranch(schema, "oneOf", """{"type":"array"}""") },
                Mutation("add an overlapping oneOf branch", "oneOf") { schema -> withBranch(schema, "oneOf", """{"maxLength":3}""") },
                Mutation("add an anyOf branch", "anyOf") { schema -> withBranch(schema, "anyOf", """{"type":"array"}""") },
                Mutation("another discriminator", "discriminator") { schema ->
                    schema.takeIf { "discriminator" in it }?.with("discriminator", json("""{"propertyName":"other"}"""))
                },
                Mutation("another \$ref", "\$ref") { schema ->
                    schema.takeIf { "\$ref" in it }?.with("\$ref", json("\"https://a.invalid/b.json\""))
                },
            )

    private fun withBranch(
        schema: JsonObject,
        keyword: String,
        branch: String,
    ): JsonObject? = schema.list(keyword).takeIf { it.isNotEmpty() }?.let { schema.with(keyword, JsonArray(it + json(branch))) }

    private fun nulls(version: String): List<Mutation> {
        val is30 = version == "3.0"
        val only = if (is30) NULL_30 else NULL_31

        fun besideNull(
            keyword: String,
            schema: JsonObject,
        ): JsonObject = JsonObject(mapOf(keyword to JsonArray(listOf(schema, json(only)))))

        // No reference in the documents leads to a schema that accepts null.
        fun rejects(schema: JsonObject): Boolean = "\$ref" in schema || (schema.types().isNotEmpty() && !schema.isNullable())

        fun accepts(schema: JsonObject): Boolean =
            schema.isEmpty() || (schema.isNullable() && "enum" !in schema) || json(only) in schema.list("anyOf")

        return listOf(
            Mutation("accept null in the type", "type") { schema ->
                val type = schema.types().singleOrNull()?.takeIf { !schema.isNullable() && "enum" !in schema }
                type?.let { if (is30) schema.with("nullable", JsonPrimitive(true)) else schema.with("type", json("""["$it","null"]""")) }
            },
            Mutation("reject null in the type", "type") { schema ->
                val type = schema.types().singleOrNull()?.takeIf { schema.isNullable() && "enum" !in schema }
                type?.let { if (is30) JsonObject(schema - "nullable") else schema.with("type", JsonPrimitive(it)) }
            },
            Mutation("drop null from the enum", "enum") { schema ->
                val values = schema.list("enum")
                if (JsonNull in values) schema.with("enum", JsonArray(values - JsonNull)) else null
            },
            Mutation("accept null by anyOf", null) { schema -> schema.takeIf(::rejects)?.let { besideNull("anyOf", it) } },
            Mutation("accept null by oneOf", null) { schema -> schema.takeIf(::rejects)?.let { besideNull("oneOf", it) } },
            Mutation("repeat null by anyOf", null) { schema -> schema.takeIf(::accepts)?.let { besideNull("anyOf", it) } },
            Mutation("repeat null by oneOf", null) { schema -> schema.takeIf(::accepts)?.let { besideNull("oneOf", it) } },
        )
    }

    private fun rewrites(): List<Mutation> =
        listOf("allOf", "anyOf", "oneOf").map { keyword ->
            Mutation("wrap in one $keyword", null) { schema -> JsonObject(mapOf(keyword to JsonArray(listOf(schema)))) }
        } +
            Mutation("reorder required", null) { schema -> reversed(schema, "required") } +
            Mutation("reorder enum", null) { schema -> reversed(schema, "enum") } +
            annotations.map { (keyword, value) ->
                Mutation("annotate $keyword", null) { schema -> schema.with(keyword, json(value)) }
            }

    fun all(version: String): List<Mutation> =
        removals() + additions(version) + limits() + values() + objects() + compositions() + nulls(version) + rewrites()
}
