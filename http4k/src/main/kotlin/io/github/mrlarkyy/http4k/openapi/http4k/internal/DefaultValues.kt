package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the default values of optional properties, which descriptors do not carry, from an example: the example is
 * encoded, the optional keys of one object are removed, and decoding the result shows what the constructor fills in.
 *
 * Every object of a class in the example is read that way and all must agree. For one of them [ConstantDefaults] decodes
 * further, after the clock has moved and with changed values, and drops every value that may not be a constant.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DefaultValues(
    json: Json,
    private val maxDepth: Int = DescriptorWalker.MAX_DEPTH,
    overrides: SchemaOverrides = SchemaOverrides.Builder().build(),
) {
    private val polymorphic = PolymorphicDescriptors(json)
    private val leaves = ExampleLeaves(maxDepth, polymorphic, overrides)
    private val resolver = ElementResolver(maxDepth, overrides)
    private val omitted = overrides.omittedDefaults

    // The format of the contract may leave defaults and nulls out, which would hide them here.
    private val json =
        Json(json) {
            encodeDefaults = true
            explicitNulls = true
        }

    /** The JSON of [example], of which [probe] reads an object, or null when its serializer rejects it. */
    fun <T> encode(
        serializer: KSerializer<T>,
        example: T,
    ): JsonElement? =
        attempt { json.encodeToJsonElement(serializer, example) }
            // A tree cannot be built when a class is written as a single value at the root, but the text can.
            ?: attempt { json.parseToJsonElement(json.encodeToString(serializer, example)) }

    /**
     * The defaults of the definitions of [schema] that occur in the [encoded] example, by schema name and property. A
     * definition that does not occur, or any in an example that cannot be decoded at all, is absent, so another example
     * may still tell. One with an object that is rejected only without its optional keys has no defaults, because they
     * may depend on what that object holds. A property without a usable default is absent from its definition, and so is
     * one whose default shows a text of an omitted one. The decodings are taken from [budget]; once it is spent, the
     * result is incomplete and the caller has to drop all of it.
     *
     * [clockChecked] holds the definitions that were read after a tick of the clock and gets those of this call, so the
     * items of one list wait for one tick.
     */
    fun <T> probe(
        serializer: KSerializer<T>,
        encoded: JsonObject,
        schema: WalkedSchema,
        clockChecked: MutableSet<String>,
        budget: DecodingBudget,
    ): Map<String, Map<String, JsonElement>> {
        val occurrences = sortedMapOf<String, MutableList<Occurrence>>()
        find(schema, schema.root, encoded, emptyList(), occurrences)
        val probe = Probe(serializer, encoded, budget)
        val decoded = occurrences.mapValues { (_, found) -> probe.decodeStripped(found) }
        if (budget.isSpent) return emptyMap()
        val rejected = decoded.filterValues { it.isRejected }.mapValues { emptyMap<String, JsonElement>() }
        val known = decoded.filterValues { !it.isRejected && it.objects.isNotEmpty() }
        if (known.isEmpty()) return rejected
        if (clockChecked.addAll(known.keys)) awaitClockTick()
        val omittedValues = decoded.flatMap { (name, stripped) -> omittedIn(schema.definitions.getValue(name), stripped) }
        val hidden = OmittedTexts(omittedValues, polymorphic, resolver)
        return rejected +
            known.mapValues { (name, stripped) ->
                val definition = schema.definitions.getValue(name)
                probe.constants(stripped.objects).filter { (property, value) ->
                    isWritable(value) && !hidden.areIn(elementOf(definition, property), value)
                }
            }
    }

    private fun elementOf(
        definition: WalkedSchema.Definition,
        property: String,
    ): SerialDescriptor = definition.descriptor.getElementDescriptor(definition.descriptor.getElementIndex(property))

    /** What the constructor gave to the properties of [definition] whose default the user left out, with their type. */
    private fun omittedIn(
        definition: WalkedSchema.Definition,
        stripped: Stripped,
    ): List<Pair<SerialDescriptor, JsonElement>> {
        val properties = omitted[definition.descriptor.serialName].orEmpty()
        return stripped.objects.flatMap { (_, decoded) ->
            properties.mapNotNull { property -> decoded[property]?.let { elementOf(definition, property) to it } }
        }
    }

    private fun find(
        schema: WalkedSchema,
        name: String,
        value: JsonObject,
        path: List<String>,
        found: MutableMap<String, MutableList<Occurrence>>,
    ) {
        val definition = schema.definitions.getValue(name)
        val model = definition.model
        if (model is SchemaModel.OneOf) {
            val subclass = polymorphic.subclassOf(definition.descriptor, value)?.serialName
            val variant = model.mapping[subclass]?.let { schema.definitions.getValue(it).model } as? SchemaModel.Variant
            if (variant != null) find(schema, variant.ref, value, path, found)
            return
        }
        if (model is SchemaModel.Alias) {
            findIn(schema, model.use.schema, value, path, found)
            return
        }
        if (definition.optionalElements.isNotEmpty()) {
            found.getOrPut(name) { ArrayList() } += Occurrence(definition, value, path)
        }
        if (model !is SchemaModel.Object) return
        for ((property, use) in model.properties) {
            val child = value[property] ?: continue
            findIn(schema, use.schema, child, path + property, found)
        }
    }

    /** Looks for definitions in [value], which [model] describes, including in list items and map values. */
    private fun findIn(
        schema: WalkedSchema,
        model: SchemaModel,
        value: JsonElement,
        path: List<String>,
        found: MutableMap<String, MutableList<Occurrence>>,
    ) {
        if (path.size > maxDepth) return
        when {
            model is SchemaModel.Ref && value is JsonObject -> {
                find(schema, model.name, value, path, found)
            }

            model is SchemaModel.Array && value is JsonArray -> {
                value.forEachIndexed { index, item -> findIn(schema, model.items.schema, item, path + index.toString(), found) }
            }

            model is SchemaModel.Dictionary && value is JsonObject -> {
                value.forEach { (key, entry) -> findIn(schema, model.values.schema, entry, path + key, found) }
            }
        }
    }

    private class Occurrence(
        val definition: WalkedSchema.Definition,
        val value: JsonObject,
        val path: List<String>,
    ) {
        val stripped = JsonObject(value - definition.optionalElements.toSet())
        val strippedText = stripped.toString()
    }

    /**
     * The occurrences of one definition that decode without their optional properties, with what they decode to, and
     * whether another one [isRejected] that way although the example itself is accepted.
     */
    private class Stripped(
        val objects: List<Pair<Occurrence, JsonObject>>,
        val isRejected: Boolean,
    )

    private inner class Probe<T>(
        private val serializer: KSerializer<T>,
        private val root: JsonObject,
        private val budget: DecodingBudget,
    ) {
        private val rootSize = sizeOf(root)
        private val isAcceptedAsGiven by lazy { recode(root) != null }

        /**
         * The different ones of the [occurrences] of one definition without their optional properties. The smallest is
         * first, so the order does not depend on where they are in the example.
         */
        fun decodeStripped(occurrences: List<Occurrence>): Stripped {
            val different =
                occurrences
                    .sortedWith(compareBy({ it.strippedText.length }, { it.strippedText }, { it.value.toString() }))
                    .distinctBy { it.stripped }
            var isRejected = false
            val objects = ArrayList<Pair<Occurrence, JsonObject>>()
            for (occurrence in different) {
                val input = root.replaced(occurrence.path, occurrence.stripped)
                val decoded = recode(input)
                if (decoded == null) {
                    isRejected = isRejected || isAcceptedAsGiven
                } else {
                    // An item that a set merged with another one is not found again, which is no rejection.
                    follow(decoded, input, occurrence.path)?.let { objects += occurrence to it }
                }
            }
            return Stripped(objects, isRejected)
        }

        /** The constant defaults of a definition whose [objects] are the result of [decodeStripped]. */
        fun constants(objects: List<Pair<Occurrence, JsonObject>>): Map<String, JsonElement> {
            val (occurrence, first) = objects.first()
            val optional = occurrence.definition.optionalElements.toSet()
            val agreed = first.filter { (name, value) -> name in optional && objects.all { it.second[name] == value } }
            return ConstantDefaults(
                occurrence.definition.descriptor,
                occurrence.value,
                occurrence.stripped,
                first,
                agreed,
                leaves,
                budget,
            ) { decode(occurrence, it) }.find()
        }

        /** The object at the path of [occurrence] after the example went through its class with [value] in that place. */
        private fun decode(
            occurrence: Occurrence,
            value: JsonObject,
        ): JsonObject? {
            val input = root.replaced(occurrence.path, value)
            return recode(input)?.let { follow(it, input, occurrence.path) }
        }

        /** The JSON of what [input] is decoded to, or null when it is rejected or the budget is spent. */
        private fun recode(input: JsonObject): JsonElement? {
            if (!budget.spend(rootSize)) return null
            return attempt { json.encodeToJsonElement(serializer, json.decodeFromJsonElement(serializer, input)) }
        }

        // A set may merge or reorder its items after decoding, so an item is the one left over without all the others.
        private fun follow(
            decoded: JsonElement,
            input: JsonElement,
            path: List<String>,
        ): JsonObject? {
            var result = decoded
            var source = input
            for (key in path) {
                val from = source
                val to = result
                if (from is JsonArray) {
                    val index = key.toInt()
                    if (to !is JsonArray || to.size != from.size) return null
                    source = from[index]
                    result = leftOver(from, index, to) ?: return null
                } else {
                    source = (from as JsonObject).getValue(key)
                    result = (to as? JsonObject)?.get(key) ?: return null
                }
            }
            return result as? JsonObject
        }

        /** The item of [to] that is left when all of [from] but the one at [index] are taken out, if it is only one. */
        private fun leftOver(
            from: JsonArray,
            index: Int,
            to: JsonArray,
        ): JsonElement? {
            val others = HashMap<JsonElement, Int>()
            from.forEachIndexed { at, item -> if (at != index) others.merge(item, 1, Int::plus) }
            return to
                .filter { item ->
                    val count = others[item] ?: 0
                    if (count > 0) others[item] = count - 1
                    count == 0
                }.singleOrNull()
        }
    }

    private fun sizeOf(element: JsonElement): Long =
        when (element) {
            is JsonArray -> 1 + element.sumOf(::sizeOf)
            is JsonObject -> 1 + element.values.sumOf(::sizeOf)
            is JsonPrimitive -> 1
        }

    // The format may allow NaN and the infinities, which are written without quotes but are no JSON.
    private fun isWritable(default: JsonElement): Boolean = isFinite(default) && default.toString().length <= MAX_DEFAULT_LENGTH

    private fun isFinite(element: JsonElement): Boolean =
        when (element) {
            is JsonArray -> element.all(::isFinite)
            is JsonObject -> element.values.all(::isFinite)
            is JsonPrimitive -> element.isString || element.content.toDoubleOrNull()?.isFinite() != false
        }

    private fun JsonObject.replaced(
        path: List<String>,
        value: JsonObject,
    ): JsonObject = replacedAt(this, path, 0, value) as JsonObject

    private fun replacedAt(
        element: JsonElement,
        path: List<String>,
        depth: Int,
        value: JsonObject,
    ): JsonElement {
        if (depth == path.size) return value
        val key = path[depth]
        if (element is JsonArray) {
            val items = element.toMutableList()
            val index = key.toInt()
            items[index] = replacedAt(items[index], path, depth + 1, value)
            return JsonArray(items)
        }
        val properties = element as JsonObject
        return JsonObject(properties + (key to replacedAt(properties.getValue(key), path, depth + 1, value)))
    }

    // So that a default read from the clock differs between the two decodings.
    private fun awaitClockTick() {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() == start) Thread.onSpinWait()
    }

    // A missing default is valid, a broken contract is not: a constructor or serializer that rejects the example, the
    // stripped or the changed values only costs the default. The exception, which may be a checked one, is dropped
    // because it may quote a value.
    private fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (ignored: Exception) {
            null
        } catch (ignored: NotImplementedError) {
            null
        } catch (ignored: AssertionError) {
            null
        }

    internal companion object {
        /** Longest JSON of a default value that is written into a document. */
        const val MAX_DEFAULT_LENGTH = 4096
    }
}
