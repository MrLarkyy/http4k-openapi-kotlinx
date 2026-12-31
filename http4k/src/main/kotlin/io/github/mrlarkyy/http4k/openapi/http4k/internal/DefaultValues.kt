package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the default values of optional properties, which descriptors do not carry, from an example: the example is
 * encoded, the optional keys of one object are removed, and decoding the result shows what the constructor fills in.
 *
 * A second decoding, after the clock has moved and with the required values of that object changed (nested objects,
 * lists and maps included), and further ones with other optional values given, drop every value that is not a constant.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DefaultValues(
    json: Json,
    private val maxDepth: Int = DescriptorWalker.MAX_DEPTH,
) {
    private val polymorphic = PolymorphicDescriptors(json)
    private val variants = ExampleVariants(maxDepth, polymorphic)

    // The format of the contract may leave defaults and nulls out, which would hide them here.
    private val json =
        Json(json) {
            encodeDefaults = true
            explicitNulls = true
        }

    /** The JSON of [example] that [probe] reads, or null when its serializer rejects it or writes no object. */
    fun <T> encode(
        serializer: KSerializer<T>,
        example: T,
    ): JsonObject? = attempt { json.encodeToJsonElement(serializer, example) } as? JsonObject

    /**
     * The defaults of the definitions of [schema] that occur in the [encoded] example, by schema name and property. A
     * definition that does not occur or cannot be decoded without its optional keys is absent, so another example may
     * still tell; a property without a usable default is absent from its definition.
     */
    fun <T> probe(
        serializer: KSerializer<T>,
        encoded: JsonObject,
        schema: WalkedSchema,
    ): Map<String, Map<String, JsonElement>> {
        val occurrences = LinkedHashMap<String, Occurrence>()
        find(schema, schema.root, encoded, emptyList(), occurrences)
        val probe = Probe(serializer, encoded)
        val firsts =
            occurrences.mapValues { (_, occurrence) -> probe.decode(occurrence, occurrence.stripped) }
        if (firsts.values.all { it == null }) return emptyMap()
        awaitClockTick()
        val result = LinkedHashMap<String, Map<String, JsonElement>>()
        for ((name, occurrence) in occurrences) {
            val first = firsts[name] ?: continue
            probe.constants(occurrence, first)?.let { result[name] = it }
        }
        return result
    }

    private fun find(
        schema: WalkedSchema,
        name: String,
        value: JsonObject,
        path: List<String>,
        found: MutableMap<String, Occurrence>,
    ) {
        val definition = schema.definitions.getValue(name)
        val model = definition.model
        if (model is SchemaModel.OneOf) {
            val subclass = polymorphic.subclassOf(definition.descriptor, value)?.serialName
            val variant = model.mapping[subclass]?.let { schema.definitions.getValue(it).model } as? SchemaModel.Variant
            if (variant != null) find(schema, variant.ref, value, path, found)
            return
        }
        if (name !in found && definition.optionalElements.isNotEmpty()) {
            found[name] = Occurrence(definition, value, path)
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
        found: MutableMap<String, Occurrence>,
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
    }

    private inner class Probe<T>(
        private val serializer: KSerializer<T>,
        private val root: JsonObject,
    ) {
        /** The object at the path of [occurrence] after the example went through its class with [value] in that place. */
        fun decode(
            occurrence: Occurrence,
            value: JsonObject,
        ): JsonObject? {
            val input = root.replaced(occurrence.path, value)
            val decoded = attempt { json.encodeToJsonElement(serializer, json.decodeFromJsonElement(serializer, input)) }
            return decoded?.let { follow(it, input, occurrence.path) }
        }

        // A set may merge or reorder its items after decoding, so an index only counts while all other items stayed.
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
                    if (from.indices.any { it != index && to[it] != from[it] }) return null
                    source = from[index]
                    result = to[index]
                } else {
                    source = (from as JsonObject).getValue(key)
                    result = (to as? JsonObject)?.get(key) ?: return null
                }
            }
            return result as? JsonObject
        }

        /** The defaults of [first] that a second decoding confirms, or null when there is no second decoding. */
        fun constants(
            occurrence: Occurrence,
            first: JsonObject,
        ): Map<String, JsonElement>? {
            val changes = changes(occurrence, occurrence.value, optional = false)
            val allChanged = decode(occurrence, JsonObject(occurrence.stripped + changes.mapValues { it.value.first() }))
            var fixed = emptyList<JsonElement>()
            val others =
                if (allChanged != null) {
                    listOf(allChanged)
                } else {
                    // Some value cannot change, for example because the constructor checks it.
                    val single =
                        changes.mapValues { (key, values) ->
                            values.mapNotNull { decode(occurrence, JsonObject(occurrence.stripped + (key to it))) }
                        }
                    fixed = single.filterValues { it.isEmpty() }.keys.map(occurrence.value::getValue)
                    listOfNotNull(decode(occurrence, occurrence.stripped)) + single.values.flatten()
                }
            if (others.isEmpty()) return null
            val variations = variations(occurrence, changes(occurrence, first, optional = true))
            val defaults = LinkedHashMap<String, JsonElement>()
            for (name in occurrence.definition.optionalElements) {
                val value = first[name] ?: continue
                val constant =
                    others.all { it[name] == value } &&
                        variations.all { (supplied, result) -> name in supplied || result[name] == value } &&
                        // A value that could not be changed may be where this one was copied from.
                        fixed.none { holds(it, value) }
                if (constant && value.toString().length <= MAX_DEFAULT_LENGTH) defaults[name] = value
            }
            return defaults
        }

        /**
         * Decodings that are given other values for some optional elements, so that a default read from one of them
         * differs, each with the names that were given. Every two elements are apart in one of the groups, which keeps
         * the number of decodings logarithmic unless the constructor rejects a group.
         */
        private fun variations(
            occurrence: Occurrence,
            changes: Map<String, List<JsonElement>>,
        ): List<Pair<Set<String>, JsonObject>> {
            val names = changes.keys.toList()
            if (names.isEmpty()) return emptyList()
            val bits = maxOf(1, Int.SIZE_BITS - (names.size - 1).countLeadingZeroBits())
            val groups =
                (0 until bits)
                    .flatMap { bit -> (0..1).map { side -> names.filterIndexed { i, _ -> (i shr bit) and 1 == side } } }
                    .filter { it.isNotEmpty() }
            val grouped =
                groups.map { group ->
                    val given = group.associateWith { changes.getValue(it).first() }
                    decode(occurrence, JsonObject(occurrence.stripped + given))?.let { group.toSet() to it }
                }
            if (grouped.all { it != null }) return grouped.filterNotNull()
            return names.mapNotNull { name ->
                changes
                    .getValue(name)
                    .firstNotNullOfOrNull { decode(occurrence, JsonObject(occurrence.stripped + (name to it))) }
                    ?.let { setOf(name) to it }
            }
        }
    }

    // Whether [value] is [source] or a part of it, such as an item, a property or a piece of a string.
    private fun holds(
        source: JsonElement,
        value: JsonElement,
    ): Boolean {
        if (source == value) return true
        return when (source) {
            is JsonObject -> {
                source.values.any { holds(it, value) }
            }

            is JsonArray -> {
                source.any { holds(it, value) }
            }

            is JsonPrimitive -> {
                source.isString &&
                    value is JsonPrimitive &&
                    value !is JsonNull &&
                    value.content.isNotEmpty() &&
                    value.content in source.content
            }
        }
    }

    /** Other values for the required or the [optional] elements of [occurrence], as they are in [values]. */
    private fun changes(
        occurrence: Occurrence,
        values: JsonObject,
        optional: Boolean,
    ): Map<String, List<JsonElement>> {
        val descriptor = occurrence.definition.descriptor
        val changes = LinkedHashMap<String, List<JsonElement>>()
        for (index in 0 until descriptor.elementsCount) {
            if (descriptor.isElementOptional(index) != optional) continue
            val name = descriptor.getElementName(index)
            val value = values[name] ?: continue
            val others = variants.of(descriptor.getElementDescriptor(index), value)
            if (others.isNotEmpty()) changes[name] = others
        }
        return changes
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
    // stripped or the changed values only costs the default. The exception is dropped because it may quote a value.
    private fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (ignored: RuntimeException) {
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
