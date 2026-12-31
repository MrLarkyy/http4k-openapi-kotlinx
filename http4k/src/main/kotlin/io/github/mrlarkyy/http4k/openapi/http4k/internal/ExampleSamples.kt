package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Small JSON values built from a descriptor alone, for a place where the example has none. */
@OptIn(ExperimentalSerializationApi::class)
internal class ExampleSamples(
    private val polymorphic: PolymorphicDescriptors,
    private val resolver: ElementResolver,
) {
    /**
     * Values of [element] that are not null, in one group for each choice of subclasses in it: both of a Boolean, every
     * entry of an enum, otherwise the same value with each of [TEXTS] as its strings. A collection has one entry, or in a
     * map one under every key when the keys are an enum or a Boolean. Every subclass of each polymorphic type in it is in
     * some group, but not every combination of two of them, and inside a type that contains itself only the first one that
     * can be built. Empty when its required classes are nested too deeply, when that leaves out a subclass that [element]
     * or its entry may be, or when there are more than [MAX_CHOICES] groups.
     */
    fun groupsOf(element: SerialDescriptor): List<List<JsonElement>> {
        val resolved = resolver.resolve(element)
        if (resolved.override != null) return emptyList()
        val type = resolved.descriptor
        return when (type.kind) {
            PrimitiveKind.BOOLEAN -> {
                listOf(listOf(JsonPrimitive(true), JsonPrimitive(false)))
            }

            SerialKind.ENUM -> {
                listOf(List(type.elementsCount) { JsonPrimitive(type.getElementName(it)) })
            }

            else -> {
                // The text has no influence on the choices, so those at one index differ only in it.
                val byText = TEXTS.map { samples(type, it, 0, emptySet()).take(MAX_CHOICES + 1).toList() }
                val choices = byText.first().indices
                // Without any sample no default passes as constant, while some of them would leave others unseen.
                if (choices.count() > MAX_CHOICES || !haveEverySubclass(byText.first(), type)) return emptyList()
                choices.map { index -> byText.map { it[index] }.distinct() }
            }
        }
    }

    /** Whether the [samples] of [type] have each subclass that a value of it, or an entry of a collection, may be. */
    private fun haveEverySubclass(
        samples: List<JsonElement>,
        type: SerialDescriptor,
    ): Boolean {
        val entry = resolver.entryOf(type)
        val base = entry ?: type
        if (base.kind !is PolymorphicKind) return true
        val values = if (entry == null) samples else samples.flatMap(::entriesOf)
        val found = values.mapNotNullTo(HashSet()) { value -> (value as? JsonObject)?.let { polymorphic.subclassOf(base, it) }?.serialName }
        return polymorphic.subclasses(base).all { it.serialName in found }
    }

    private fun entriesOf(collection: JsonElement): Collection<JsonElement> =
        when (collection) {
            is JsonArray -> collection
            is JsonObject -> collection.values
            is JsonPrimitive -> emptyList()
        }

    /** One value of [element] for each choice of subclasses; those of the types in [outer] are not chosen again. */
    private fun samples(
        element: SerialDescriptor,
        text: String,
        depth: Int,
        outer: Set<String>,
    ): Sequence<JsonElement> {
        val resolved = resolver.resolve(element)
        if (resolved.override != null) return emptySequence()
        val type = resolved.descriptor
        return when (type.kind) {
            PrimitiveKind.STRING -> sequenceOf(JsonPrimitive(text))
            PrimitiveKind.CHAR -> sequenceOf(JsonPrimitive("x"))
            PrimitiveKind.BOOLEAN -> sequenceOf(JsonPrimitive(true))
            is PrimitiveKind -> sequenceOf(JsonPrimitive(1))
            SerialKind.ENUM -> if (type.elementsCount == 0) emptySequence() else sequenceOf(JsonPrimitive(type.getElementName(0)))
            StructureKind.LIST -> listSamples(type, text, depth, outer)
            StructureKind.MAP -> mapSamples(type, text, depth, outer)
            StructureKind.CLASS, StructureKind.OBJECT -> objectSamples(type, text, depth, outer)
            is PolymorphicKind -> subclassSamples(type, text, depth, outer)
            else -> emptySequence()
        }
    }

    // Only a collection that is asked for has an item: those inside a sample are empty, which keeps it small.
    private fun listSamples(
        list: SerialDescriptor,
        text: String,
        depth: Int,
        outer: Set<String>,
    ): Sequence<JsonArray> {
        if (depth > 0) return sequenceOf(JsonArray(emptyList()))
        return samples(list.getElementDescriptor(0), text, 1, outer).map { JsonArray(listOf(it)) }
    }

    private fun mapSamples(
        map: SerialDescriptor,
        text: String,
        depth: Int,
        outer: Set<String>,
    ): Sequence<JsonObject> {
        if (depth > 0) return sequenceOf(JsonObject(emptyMap()))
        val key = map.getElementDescriptor(0)
        val samplesOfKey =
            when (resolver.resolve(key).descriptor.kind) {
                // A default may ask for any one of them.
                PrimitiveKind.BOOLEAN, SerialKind.ENUM -> groupsOf(key).flatten()

                // Any other key is a scalar too, so it has no choices.
                else -> samples(key, text, 1, outer).take(1).toList()
            }
        val keys = samplesOfKey.filterIsInstance<JsonPrimitive>().map { it.content }
        if (keys.isEmpty()) return emptySequence()
        return samples(map.getElementDescriptor(1), text, 1, outer).map { value -> JsonObject(keys.associateWith { value }) }
    }

    private fun subclassSamples(
        base: SerialDescriptor,
        text: String,
        depth: Int,
        outer: Set<String>,
    ): Sequence<JsonObject> {
        val discriminator = polymorphic.discriminator(base)
        val all =
            polymorphic.subclasses(base).asSequence().flatMap { subclass ->
                objectSamples(subclass, text, depth, outer + base.serialName)
                    .map { JsonObject(it + (discriminator to JsonPrimitive(subclass.serialName))) }
            }
        // Types that contain each other would multiply the choices.
        return if (base.serialName in outer) all.take(1) else all
    }

    /** The first value of every required property, and then each other value of a single property. */
    private fun objectSamples(
        type: SerialDescriptor,
        text: String,
        depth: Int,
        outer: Set<String>,
    ): Sequence<JsonObject> =
        sequence {
            if (depth >= MAX_DEPTH) return@sequence
            val first = LinkedHashMap<String, JsonElement>()
            for (index in 0 until type.elementsCount) {
                if (type.isElementOptional(index)) continue
                val element = type.getElementDescriptor(index)
                first[type.getElementName(index)] =
                    if (resolver.resolve(element).nullable) {
                        JsonNull
                    } else {
                        samples(element, text, depth + 1, outer).firstOrNull() ?: return@sequence
                    }
            }
            yield(JsonObject(first))
            for (index in 0 until type.elementsCount) {
                val element = type.getElementDescriptor(index)
                if (resolver.resolve(element).nullable) continue
                val values = samples(element, text, depth + 1, outer).take(MAX_CHOICES + 1).toList()
                // The value that the constructor gives to an optional property may be of any subclass.
                val others = if (type.isElementOptional(index) && values.size > 1) values else values.drop(1)
                for (value in others) yield(JsonObject(first + (type.getElementName(index) to value)))
            }
        }

    private companion object {
        /** Keeps a sample small: classes that require each other would otherwise multiply. */
        const val MAX_DEPTH = 4

        /** Bounds the decodings for one place, as polymorphic types inside each other multiply their subclasses. */
        const val MAX_CHOICES = 256

        /**
         * A plain text and one of each common type that is written as a checked text, in the form that the type itself
         * writes: the times have a second because some leave out zero seconds.
         */
        val TEXTS =
            listOf(
                "x",
                "2000-01-01",
                "2000-01-01T00:00:01",
                "2000-01-01T00:00:01Z",
                "00000000-0000-0000-0000-000000000001",
            )
    }
}
