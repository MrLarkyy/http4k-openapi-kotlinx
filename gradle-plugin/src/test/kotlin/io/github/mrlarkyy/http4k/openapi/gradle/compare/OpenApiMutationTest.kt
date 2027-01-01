package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.compare.SchemaMutations.Mutation
import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals

/**
 * Changes one keyword at a time, at every place of a document, and compares which changes pass with the lists below. The
 * lists are the contract: a change that they do not name fails the check, and one that they name passes at every place
 * but its [BreakingPlaces].
 */
class OpenApiMutationTest {
    /** Schema changes after which more values are accepted: harmless in a request, breaking in a response. */
    private val widenings =
        setOf(
            "remove \$ref",
            "remove additionalProperties",
            "remove allOf",
            "remove enum",
            "remove format",
            "remove items",
            "remove maxItems",
            "remove maxLength",
            "remove maxProperties",
            "remove maximum",
            "remove minItems",
            "remove minLength",
            "remove minProperties",
            "remove minimum",
            "remove required",
            "remove type",
            "raise maxItems",
            "raise maxLength",
            "raise maxProperties",
            "raise maximum",
            "lower minItems",
            "lower minLength",
            "lower minProperties",
            "lower minimum",
            "integer to number",
            "int32 to int64",
            "add an enum value",
            "add an anyOf branch",
            "add a oneOf branch of another type",
            "drop an allOf branch",
            "make a property optional",
            "add a property to a closed object",
            "accept null in the type",
            "accept null by anyOf",
            "accept null by oneOf",
        )

    /** Schema changes after which fewer values are accepted: breaking in a request, harmless in a response. */
    private val narrowings =
        setOf(
            "add additionalProperties",
            "add allOf",
            "add enum",
            "add format",
            "add items",
            "add maxItems",
            "add maxLength",
            "add maxProperties",
            "add maximum",
            "add minItems",
            "add minLength",
            "add minProperties",
            "add minimum",
            "add required",
            "add type",
            "lower maxItems",
            "lower maxLength",
            "lower maxProperties",
            "lower maximum",
            "raise minItems",
            "raise minLength",
            "raise minProperties",
            "raise minimum",
            "number to integer",
            "drop an anyOf branch",
            "drop a oneOf branch",
            "require a property",
            "add a required property",
            "declare a required property",
            "declare a property where any was allowed",
            "reject null in the type",
            "drop null from the enum",
            "repeat null by oneOf",
        )

    /** Schema changes that pass in both directions. */
    private val harmless =
        setOf("add an optional property", "add a property to an inline allOf branch") +
            SchemaMutations.ANNOTATIONS + SchemaMutations.REWRITES

    /** What only OpenAPI 3.1 has: a keyword beside a `$ref` counts, and `const`. */
    private val narrowingsOf31 = setOf("add a sibling of \$ref", "add const")
    private val wideningsOf31 = setOf("remove const")

    /** Changes outside of schemas that pass and are listed as not compared. */
    private val notCompared =
        setOf(
            "add operation callbacks",
            "add operation unknown",
            "add parameter unknown",
            "add request body unknown",
            "add response headers",
            "add response links",
            "add response unknown",
            "add media type unknown",
            "change operation operationId",
            "remove operation operationId",
        )

    /** Changes outside of schemas that pass as compatible. */
    private val compatible =
        setOf(
            "add a path",
            "add an operation",
            "add an optional parameter",
            "add an optional request body",
            "add a media type to a request body",
            "add a media type to a response",
            "add a response",
            "remove an error response",
            "add operation x-a",
            "change operation deprecated to true",
            "change operation description",
            "change operation summary",
            "remove operation deprecated",
            "remove operation description",
            "remove operation summary",
            "remove operation tags",
            "add parameter allowEmptyValue",
            "add parameter allowReserved",
            "add parameter deprecated",
            "add parameter example",
            "add parameter x-a",
            "change parameter description",
            "change parameter required to false",
            "remove parameter description",
            "remove parameter schema",
            "remove parameter required",
            "add request body description",
            "add request body x-a",
            "change request body required to false",
            "remove request body required",
            "add response x-a",
            "change response description",
            "remove response description",
            "add media type x-a",
            "remove media type example",
        )

    /**
     * Additions that take the place of something the baseline has elsewhere, a wider media type or the inherited servers.
     * What is lost by them is reported at the added element, which is what breaks a client.
     */
    private val judgedElsewhere =
        setOf(
            "add a media type with parameters and another schema to a request body",
            "add a media type with parameters and another schema to a response",
            "add operation servers",
        )

    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun JsonElement.member(name: String): JsonElement = (this as JsonObject).getValue(name)

    private fun JsonElement.at(path: List<Any>): JsonElement =
        path.fold(this) { node, step -> if (node is JsonArray) node[step as Int] else node.member(step as String) }

    private fun golden(
        name: String,
        version: String,
    ): String = checkNotNull(javaClass.getResource("/golden/$name-$version.json")).readText()

    private fun JsonElement.edited(
        path: List<Any>,
        change: (JsonElement) -> JsonElement?,
    ): JsonElement {
        val step = path.firstOrNull() ?: return checkNotNull(change(this))
        val rest = path.drop(1)
        return when (this) {
            is JsonObject -> {
                val edited = if (rest.isEmpty()) change(getValue(step as String)) else getValue(step as String).edited(rest, change)
                JsonObject(if (edited == null) this - step else this + (step to edited))
            }

            is JsonArray -> {
                JsonArray(
                    flatMapIndexed { index, element ->
                        when {
                            index != step -> listOf(element)
                            rest.isEmpty() -> listOfNotNull(change(element))
                            else -> listOf(element.edited(rest, change))
                        }
                    },
                )
            }

            is JsonPrimitive -> {
                error("nothing at $path")
            }
        }
    }

    /** Every schema object in [schema], with the way to it. */
    private fun places(
        schema: JsonElement,
        path: List<Any>,
    ): List<List<Any>> {
        if (schema !is JsonObject) return emptyList()
        val named = (schema["properties"] as? JsonObject).orEmpty().flatMap { (name, child) -> places(child, path + "properties" + name) }
        val single = listOf("items", "additionalProperties").flatMap { name -> places(schema[name] ?: JsonArray(emptyList()), path + name) }
        val branches =
            listOf("oneOf", "anyOf", "allOf").flatMap { name ->
                (schema[name] as? JsonArray).orEmpty().flatMapIndexed { index, child -> places(child, path + name + index) }
            }
        return listOf(path) + named + single + branches
    }

    private fun placesIn(document: JsonElement): List<List<Any>> =
        (document.member("components").member("schemas") as JsonObject).flatMap { (name, schema) ->
            places(schema, listOf("components", "schemas", name))
        }

    /** The operations of a golden document, with [schemas] used by [direction] alone from the schema named `Item`. */
    private fun document(
        version: String,
        direction: Direction,
        schemas: Map<String, JsonElement>,
    ): JsonElement {
        val contract = json(golden("contract-serializable", version))
        val used = """{"application/json":{"schema":{"${'$'}ref":"#/components/schemas/Item"}}}"""
        val content = mapOf(Direction.REQUEST to "{}", Direction.RESPONSE to "{}") + (direction to used)
        return contract
            .edited(listOf("components")) { JsonObject(mapOf("schemas" to JsonObject(schemas))) }
            .edited(listOf("paths", "/items", "post", "requestBody", "content")) { json(content.getValue(Direction.REQUEST)) }
            .edited(listOf("paths", "/items", "post", "responses", "200", "content")) { json(content.getValue(Direction.RESPONSE)) }
            .edited(listOf("paths", "/items/{id}")) { null }
    }

    private fun schemasOf(text: String): Map<String, JsonElement> = json(text).member("components").member("schemas") as JsonObject

    /** The schemas of the golden documents and [SchemaMutations.keywords], which holds the keywords that those lack. */
    private fun richSchemas(version: String): Map<String, JsonElement> {
        val collections = golden("collections", version).replace("schemas/Item\"", "schemas/Entry\"").replace("\"Item\":", "\"Entry\":")
        val roots =
            listOf("Catalog", "Drawing", "Kinds", "Contract", "Keywords")
                .map { """"$it":{"${'$'}ref":"#/components/schemas/$it"}""" }
        val contract = golden("contract-serializable", version).replace("\"Item\":", "\"Contract\":")
        return listOf(collections, golden("polymorphic", version), golden("kinds", version), contract)
            .fold(SchemaMutations.TARGETS) { all, text -> all + schemasOf(text) } +
            ("Keywords" to json(SchemaMutations.keywords(version))) +
            ("Item" to json("""{"type":"object","properties":{${roots.joinToString()}}}"""))
    }

    private fun isBreaking(
        baseline: JsonElement,
        current: JsonElement,
    ): Boolean = compared(baseline, current).any { it.severity == ChangeSeverity.BREAKING }

    private fun compared(
        baseline: JsonElement,
        current: JsonElement,
    ): List<Change> = OpenApiComparison(baseline as JsonObject, current as JsonObject).compare()

    /** What became of one mutation at one place; [unresolved] are the changes whose pointer neither document has. */
    private data class Outcome(
        val mutation: String,
        val place: String,
        val passes: Boolean,
        val unresolved: List<String>,
    )

    private fun List<Outcome>.unresolved(): List<String> =
        flatMap { outcome -> outcome.unresolved.map { "${outcome.mutation} at ${outcome.place} reports $it" } }

    /** The outcome of each of the [mutations] at every place of [document] where it applies. */
    private fun outcomes(
        document: JsonElement,
        mutations: List<Mutation>,
    ): List<Outcome> =
        placesIn(document).flatMap { path ->
            val union = if (path.last() is Int) document.at(path.dropLast(1)) as JsonArray else JsonArray(emptyList())
            mutations
                .filter { SchemaMutations.changesUnion(it, document.at(path), union) }
                .mapNotNull { mutation ->
                    mutated(document, path, listOf(mutation))?.let { current ->
                        val changes = compared(document, current)
                        Outcome(
                            mutation.name,
                            path.drop(2).joinToString("/"),
                            changes.none { it.severity == ChangeSeverity.BREAKING },
                            ReportedPointers.unresolved(document, current, changes),
                        )
                    }
                }
        }

    private fun List<Outcome>.placesByMutation(): Map<String, Set<String>> =
        groupBy({ it.mutation }, { it.place }).mapValues { (_, places) -> places.toSet() }.toSortedMap()

    private fun mutated(
        document: JsonElement,
        path: List<Any>,
        mutations: List<Mutation>,
    ): JsonElement? {
        var applied = true
        val current =
            document.edited(path) { schema ->
                mutations.fold(schema as JsonObject) { result, mutation ->
                    mutation.change(result) ?: result.also { applied = false }
                }
            }
        return current.takeIf { applied }
    }

    private fun perVersionAndDirection(check: (String, Direction) -> Unit): List<DynamicTest> =
        listOf("3.0", "3.1").flatMap { version ->
            Direction.entries.map { direction ->
                dynamicTest("in a ${direction.name.lowercase()} of OpenAPI $version") { check(version, direction) }
            }
        }

    private fun allowed(
        version: String,
        direction: Direction,
    ): Set<String> {
        val is31 = version == "3.1"
        return harmless +
            when (direction) {
                Direction.REQUEST -> widenings + if (is31) wideningsOf31 else emptySet()
                Direction.RESPONSE -> narrowings + if (is31) narrowingsOf31 else emptySet()
            }
    }

    @TestFactory
    fun `only the listed changes of a schema pass`(): List<DynamicTest> =
        perVersionAndDirection { version, direction ->
            val document = document(version, direction, richSchemas(version))
            val allowed = allowed(version, direction)

            val (passing, breaking) = outcomes(document, SchemaMutations.all(version)).partition { it.passes }

            val passed = passing.placesByMutation()
            assertEquals(allowed.sorted(), passed.keys.sorted(), "passed at ${passed - allowed}, never at ${allowed - passed.keys}")
            val broken = breaking.filter { it.mutation in allowed }.placesByMutation()
            val expected = BreakingPlaces.of(version, direction)
            val differences =
                (expected.keys + broken.keys).sorted().flatMap { mutation ->
                    val listed = expected[mutation].orEmpty()
                    val actual = broken[mutation].orEmpty()
                    (listed - actual).map { "$mutation passes at $it" } + (actual - listed).map { "$mutation breaks at $it" }
                }
            assertEquals(emptyList(), differences)
        }

    /** The [schemas] with each one in them as the last member of a [keyword], after the [others]. */
    private fun wrapped(
        schemas: Map<String, JsonElement>,
        keyword: String,
        others: List<JsonElement> = emptyList(),
    ): Map<String, JsonElement> {
        val places = schemas.flatMap { (name, schema) -> places(schema, listOf(name)) }.sortedByDescending { it.size }
        return places.fold<List<Any>, JsonElement>(JsonObject(schemas)) { all, path ->
            all.edited(path) { JsonObject(mapOf(keyword to JsonArray(others + it))) }
        } as JsonObject
    }

    @TestFactory
    fun `every change of a schema is reported where one of the documents has it`(): List<DynamicTest> =
        perVersionAndDirection { version, direction ->
            val keywords = mapOf("Item" to json(SchemaMutations.keywords(version))) + SchemaMutations.TARGETS
            val entangled = SchemaMutations.entangled(version).map { schemasOf("""{"components":{"schemas":$it}}""") }
            val composed =
                listOf(
                    wrapped(keywords, "allOf"),
                    wrapped(keywords, "oneOf"),
                    wrapped(keywords, "anyOf", listOf(json(SchemaMutations.nullOnly(version)))),
                )
            val documents = listOf(richSchemas(version)) + composed + entangled

            val unresolved = documents.flatMap { outcomes(document(version, direction, it), SchemaMutations.all(version)).unresolved() }

            assertEquals(emptyList(), unresolved)
        }

    @TestFactory
    fun `no change passes in schemas that apply to the same values`(): List<DynamicTest> =
        perVersionAndDirection { version, direction ->
            val mutations = SchemaMutations.all(version).filter { it.name !in SchemaMutations.REWRITES }
            val passed =
                SchemaMutations.entangled(version).flatMap { root ->
                    val document = document(version, direction, schemasOf("""{"components":{"schemas":$root}}"""))
                    outcomes(document, mutations)
                        .filter { it.passes && it.mutation !in SchemaMutations.ANNOTATIONS }
                        .map { "${it.mutation} at ${it.place} of $root" }
                }

            assertEquals(emptyList(), passed)
        }

    /** The pairs in which the second change takes back what the first one broke. */
    private fun takenBack(
        version: String,
        direction: Direction,
    ): Set<String> =
        when {
            direction == Direction.REQUEST -> {
                setOf(
                    "add a required property and remove required",
                    // The type is the one that a member of the removed allOf had.
                    "add type and remove allOf",
                )
            }

            version == "3.1" -> {
                setOf(
                    "accept null in the type and add allOf",
                    "accept null in the type and add const",
                    "accept null in the type and add enum",
                    "remove \$ref and add type",
                    "remove \$ref and add allOf",
                    "remove type and add allOf",
                    "remove const and add enum",
                )
            }

            else -> {
                // The added allOf has a member with the removed type, or with the one that the reference led to.
                setOf("remove \$ref and add type", "remove \$ref and add allOf", "remove type and add allOf")
            }
        }

    @TestFactory
    fun `a change that breaks alone breaks together with a change of another keyword`(): List<DynamicTest> =
        perVersionAndDirection { version, direction ->
            val document = document(version, direction, mapOf("Item" to json(SchemaMutations.keywords(version))) + SchemaMutations.TARGETS)
            val mutations = SchemaMutations.all(version).filter { it.keyword != null }
            val passed =
                placesIn(document)
                    .flatMap { path ->
                        val breaking =
                            mutations.filter { mutation ->
                                mutated(document, path, listOf(mutation))?.let { isBreaking(document, it) } == true
                            }
                        breaking.flatMap { first ->
                            mutations
                                .filter { second -> second.keyword != first.keyword }
                                .filter { second ->
                                    mutated(document, path, listOf(first, second))?.let { !isBreaking(document, it) } == true
                                }.map { second -> "${first.name} and ${second.name}" to path.drop(2).joinToString("/") }
                        }
                    }.toMap()

            assertEquals(takenBack(version, direction).sorted(), passed.keys.sorted(), "passed at $passed")
        }

    /** The objects of [contract] outside of its schemas, by what they are. */
    private fun contractPlaces(contract: JsonElement): List<Pair<String, List<Any>>> {
        val create = listOf("paths", "/items", "post")
        val fetch = listOf("paths", "/items/{id}", "get")
        val parameters = (contract.at(fetch + "parameters") as JsonArray).indices
        return listOf(
            "operation" to create,
            "operation" to fetch,
            "request body" to create + "requestBody",
            "response" to create + "responses" + "200",
            "response" to fetch + "responses" + "404",
            "media type" to create + "requestBody" + "content" + "application/json",
            "media type" to create + "responses" + "200" + "content" + "application/json",
        ) + parameters.map { "parameter" to fetch + "parameters" + it }
    }

    private val addedMembers =
        mapOf(
            "operation" to """{"callbacks":{"c":{}},"security":[{"k":[]}],"servers":[{"url":"/other"}],"unknown":1,"x-a":1}""",
            "parameter" to
                """{"allowEmptyValue":true,"allowReserved":true,"content":{"text/plain":{}},"deprecated":true,"example":"a",
                    "explode":"flip","style":"label","unknown":1,"x-a":1}""",
            "request body" to """{"description":"a","unknown":1,"x-a":1}""",
            "response" to """{"headers":{"h":{}},"links":{"l":{}},"unknown":1,"x-a":1}""",
            "media type" to """{"encoding":{"a":{"contentType":"text/plain"}},"unknown":1,"x-a":1}""",
        )

    /** Each member of [node] removed, unless it is empty, or replaced, and each of [addedMembers] added. */
    private fun memberChanges(
        kind: String,
        node: JsonObject,
    ): List<Mutation> {
        fun replacing(
            verb: String,
            name: String,
            value: JsonElement,
            suffix: String = "",
        ): Mutation = Mutation("$verb $kind $name$suffix", name) { JsonObject(it + (name to value)) }

        val empty = setOf(JsonArray(emptyList()), JsonObject(emptyMap()))
        val removed = node.filterValues { it !in empty }.keys.map { name -> Mutation("remove $kind $name", name) { JsonObject(it - name) } }
        val replaced =
            node.entries.mapNotNull { (name, value) ->
                val text = (value as? JsonPrimitive)?.content
                val flipped = text?.toBooleanStrictOrNull()?.not()
                when {
                    flipped != null -> replacing("change", name, JsonPrimitive(flipped), " to $flipped")
                    text != null -> replacing("change", name, JsonPrimitive("$text-other"))
                    name == "schema" -> replacing("change", name, json("""{"type":"boolean"}"""))
                    else -> null
                }
            }
        val isExploded = node["in"] == JsonPrimitive("query")
        val added =
            (json(addedMembers.getValue(kind)) as JsonObject).map { (name, value) ->
                replacing("add", name, if (name == "explode") JsonPrimitive(!isExploded) else value)
            }
        return removed + replaced + added
    }

    /** [value] added as the last of the elements, or as the member [name], of what is at [path]. */
    private fun JsonElement.with(
        path: List<Any>,
        name: String,
        value: String,
    ): JsonElement =
        edited(path) { holder ->
            if (holder is JsonArray) JsonArray(holder + json(value)) else JsonObject(holder as JsonObject + (name to json(value)))
        }

    private fun elementChanges(contract: JsonElement): List<Pair<String, JsonElement>> {
        val create = listOf("paths", "/items", "post")
        val fetch = listOf("paths", "/items/{id}", "get")
        val typed = """{"schema":{"type":"string"}}"""
        return listOf(
            "add a path" to contract.with(listOf("paths"), "/other", """{"get":{}}"""),
            "remove a path" to contract.edited(listOf("paths", "/items")) { null },
            "add an operation" to contract.with(listOf("paths", "/items"), "get", "{}"),
            "remove an operation" to contract.edited(create) { null },
            "add an optional parameter" to contract.with(fetch + "parameters", "", """{"name":"q","in":"query"}"""),
            "add a required parameter" to contract.with(fetch + "parameters", "", """{"name":"q","in":"query","required":true}"""),
            "remove a parameter" to contract.edited(fetch + "parameters" + 0) { null },
            "add an optional request body" to contract.with(fetch, "requestBody", """{"content":{}}"""),
            "add a required request body" to contract.with(fetch, "requestBody", """{"content":{},"required":true}"""),
            "add a media type to a request body" to contract.with(create + "requestBody" + "content", "text/plain", typed),
            "add a media type with parameters and another schema to a request body" to
                contract.with(create + "requestBody" + "content", "application/json;v=2", typed),
            "remove a media type of a request body" to
                contract.edited(create + "requestBody" + "content" + "application/json") { null },
            "add a media type to a response" to contract.with(create + "responses" + "200" + "content", "text/plain", typed),
            "add a media type with parameters and another schema to a response" to
                contract.with(create + "responses" + "200" + "content", "application/json;v=2", typed),
            "remove a media type of a response" to
                contract.edited(create + "responses" + "200" + "content" + "application/json") { null },
            "add a response" to contract.with(create + "responses", "409", """{"description":"a"}"""),
            "remove an error response" to contract.edited(fetch + "responses" + "404") { null },
            "remove a successful response" to contract.edited(create + "responses" + "200") { null },
        )
    }

    /** The strictest class of the changes; breaking as well when [current] is no valid document any more. */
    private fun severity(
        baseline: JsonElement,
        current: JsonElement,
    ): ChangeSeverity? {
        val changes =
            try {
                OpenApiComparison(baseline as JsonObject, current as JsonObject).compare()
            } catch (_: DocumentException) {
                return ChangeSeverity.BREAKING
            }
        return listOf(ChangeSeverity.BREAKING, ChangeSeverity.NOT_COMPARED, ChangeSeverity.COMPATIBLE)
            .firstOrNull { severity -> changes.any { it.severity == severity } }
    }

    private fun changed(
        contract: JsonElement,
        path: List<Any>,
        mutations: List<Mutation>,
    ): JsonElement = checkNotNull(mutated(contract, path, mutations))

    @TestFactory
    fun `only the listed changes outside of schemas pass`(): List<DynamicTest> =
        listOf("3.0", "3.1").map { version ->
            dynamicTest("of OpenAPI $version") {
                val contract = json(golden("contract-serializable", version))
                val changes =
                    elementChanges(contract) +
                        contractPlaces(contract).flatMap { (kind, path) ->
                            memberChanges(kind, contract.at(path) as JsonObject).map { it.name to changed(contract, path, listOf(it)) }
                        }

                val classes = changes.groupBy({ (_, current) -> severity(contract, current) }, { (name, _) -> name })

                assertEquals(notCompared.sorted(), classes[ChangeSeverity.NOT_COMPARED].orEmpty().distinct().sorted())
                val passed = (classes[ChangeSeverity.COMPATIBLE].orEmpty() + classes[null].orEmpty()).toSet()
                assertEquals(compatible.sorted(), passed.sorted(), "passed: ${passed - compatible}, not: ${compatible - passed}")
            }
        }

    @TestFactory
    fun `every change outside of schemas is reported where one of the documents has it`(): List<DynamicTest> =
        listOf("3.0", "3.1").map { version ->
            dynamicTest("of OpenAPI $version") {
                val contract = json(golden("contract-serializable", version))
                val fetch = listOf("paths", "/items/{id}", "get")
                val fillers = List(9) { json("""{"name":"filler$it","in":"query"}""") }
                val moved = contract.edited(fetch + "parameters") { JsonArray(fillers + (it as JsonArray)) }
                val changes =
                    elementChanges(contract) +
                        contractPlaces(contract).flatMap { (kind, path) ->
                            memberChanges(kind, contract.at(path) as JsonObject)
                                .filter { it.keyword !in setOf("in", "name") || kind != "parameter" }
                                .map { it.name to changed(contract, path, listOf(it)) }
                        }

                val unresolved =
                    changes
                        .filter { (name, _) -> name !in judgedElsewhere }
                        .flatMap { (name, current) ->
                            listOf(contract, moved).flatMap { baseline ->
                                ReportedPointers.unresolved(baseline, current, compared(baseline, current)).map { "$name: $it" }
                            }
                        }

                assertEquals(emptyList(), unresolved)
            }
        }

    @TestFactory
    fun `a change outside of schemas that breaks alone breaks together with one of another member`(): List<DynamicTest> =
        listOf("3.0", "3.1").map { version ->
            dynamicTest("of OpenAPI $version") {
                val contract = json(golden("contract-serializable", version))
                val passed =
                    contractPlaces(contract).flatMap { (kind, path) ->
                        val mutations = memberChanges(kind, contract.at(path) as JsonObject)
                        val breaking =
                            mutations.filter { severity(contract, changed(contract, path, listOf(it))) == ChangeSeverity.BREAKING }
                        breaking.flatMap { first ->
                            mutations
                                .filter { second -> second.keyword != first.keyword }
                                .filter { severity(contract, changed(contract, path, listOf(first, it))) != ChangeSeverity.BREAKING }
                                .map { second -> "${first.name} and ${second.name}" }
                        }
                    }

                assertEquals(emptyList(), passed)
            }
        }
}
