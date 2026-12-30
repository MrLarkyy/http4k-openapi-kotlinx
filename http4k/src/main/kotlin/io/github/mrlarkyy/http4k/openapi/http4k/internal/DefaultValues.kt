package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Reads the default values of optional properties, which descriptors do not carry, from an example: the example is
 * encoded, the optional keys of one object are removed, and decoding the result shows what the constructor fills in.
 *
 * A second decoding, after the clock has moved and with the required primitive and enum values of that object changed,
 * drops every value that is not a constant.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DefaultValues(
    json: Json,
    private val maxDepth: Int = DescriptorWalker.MAX_DEPTH,
) {
    // The format of the contract may leave defaults and nulls out, which would hide them here.
    private val json =
        Json(json) {
            encodeDefaults = true
            explicitNulls = true
        }

    /**
     * The defaults of the definitions of [schema] that occur in [example], by schema name and property. A definition
     * that does not occur or cannot be decoded without its optional keys is absent, so another example may still tell;
     * a property without a usable default is absent from its definition.
     */
    fun <T> probe(
        serializer: KSerializer<T>,
        example: T,
        schema: WalkedSchema,
    ): Map<String, Map<String, JsonElement>> {
        val encoded = attempt { json.encodeToJsonElement(serializer, example) } as? JsonObject ?: return emptyMap()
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
        if (name !in found && definition.optionalElements.isNotEmpty()) {
            found[name] = Occurrence(definition, value, path)
        }
        if (path.size >= maxDepth) return
        for ((property, use) in definition.model.properties) {
            val ref = use.schema as? SchemaModel.Ref ?: continue
            val child = value[property] as? JsonObject ?: continue
            find(schema, ref.name, child, path + property, found)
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
            val decoded =
                attempt {
                    val input = root.replaced(occurrence.path, value)
                    json.encodeToJsonElement(serializer, json.decodeFromJsonElement(serializer, input))
                }
            return occurrence.path.fold(decoded) { element, key -> (element as? JsonObject)?.get(key) } as? JsonObject
        }

        /** The defaults of [first] that a second decoding confirms, or null when there is no second decoding. */
        fun constants(
            occurrence: Occurrence,
            first: JsonObject,
        ): Map<String, JsonElement>? {
            val changes = changes(occurrence)
            val allChanged = decode(occurrence, JsonObject(occurrence.stripped + changes))
            val others =
                if (allChanged != null) {
                    listOf(allChanged)
                } else {
                    // Some value cannot change, for example because the constructor checks it.
                    listOfNotNull(decode(occurrence, occurrence.stripped)) +
                        changes.mapNotNull { (key, value) -> decode(occurrence, JsonObject(occurrence.stripped + (key to value))) }
                }
            if (others.isEmpty()) return null
            val defaults = LinkedHashMap<String, JsonElement>()
            for (name in occurrence.definition.optionalElements) {
                val value = first[name] ?: continue
                if (others.all { it[name] == value } && value.toString().length <= MAX_DEFAULT_LENGTH) defaults[name] = value
            }
            return defaults
        }
    }

    /** Other values for the required primitive and enum elements of [occurrence], which a default could be read from. */
    private fun changes(occurrence: Occurrence): Map<String, JsonElement> {
        val descriptor = occurrence.definition.descriptor
        val changes = LinkedHashMap<String, JsonElement>()
        for (index in 0 until descriptor.elementsCount) {
            if (descriptor.isElementOptional(index)) continue
            val name = descriptor.getElementName(index)
            val value = occurrence.value[name] as? JsonPrimitive ?: continue
            if (value is JsonNull) continue
            val element = descriptor.getElementDescriptor(index).nonNullOriginal
            val changed =
                when (element.kind) {
                    PrimitiveKind.STRING -> JsonPrimitive(value.content + "x")
                    PrimitiveKind.CHAR -> JsonPrimitive(if (value.content == "x") "y" else "x")
                    PrimitiveKind.BOOLEAN -> value.booleanOrNull?.let { JsonPrimitive(!it) }
                    SerialKind.ENUM -> otherEntry(element, value.content)
                    else -> incremented(value.content)
                }
            if (changed != null) changes[name] = changed
        }
        return changes
    }

    private fun otherEntry(
        enum: SerialDescriptor,
        current: String,
    ): JsonPrimitive? =
        (0 until enum.elementsCount)
            .map(enum::getElementName)
            .firstOrNull { it != current }
            ?.let(::JsonPrimitive)

    private fun incremented(number: String): JsonPrimitive? {
        val whole = number.toLongOrNull()
        if (whole != null) return JsonPrimitive(whole + 1)
        return number.toDoubleOrNull()?.let { JsonPrimitive(it + 1) }
    }

    private fun JsonObject.replaced(
        path: List<String>,
        value: JsonObject,
    ): JsonObject {
        if (path.isEmpty()) return value
        val key = path.first()
        val child = getValue(key) as JsonObject
        return JsonObject(this + (key to child.replaced(path.subList(1, path.size), value)))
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
        }

    internal companion object {
        /** Longest JSON of a default value that is written into a document. */
        const val MAX_DEFAULT_LENGTH = 4096
    }
}
