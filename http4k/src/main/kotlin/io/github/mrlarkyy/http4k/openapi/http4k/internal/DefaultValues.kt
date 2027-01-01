package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the default values of optional properties, which descriptors do not carry, from an example: the example is
 * encoded, the optional keys of the objects of one class are removed, and decoding the result shows what the constructor
 * fills in.
 *
 * All objects of a class must agree. [ConstantDefaults] decodes them further, after the clock has moved and with changed
 * values or without a contextual one, and drops every value that may not be a constant. What is left must also be what
 * each object gets while it keeps all other values that the example gives it; when an object is rejected that way, or
 * then needs a contextual value for it, the property has no default.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DefaultValues(
    json: Json,
    maxDepth: Int = DescriptorWalker.MAX_DEPTH,
    maxDefinitions: Int = DescriptorWalker.MAX_DEFINITIONS,
    overrides: SchemaOverrides = SchemaOverrides.Builder().build(),
) {
    // The format of the contract may leave defaults and nulls out, which would hide them here.
    private val json =
        Json(json) {
            encodeDefaults = true
            explicitNulls = true
        }
    private val contextuals = NullableContextuals(this.json)
    private val polymorphic = PolymorphicDescriptors(json)
    private val equivalence = DescriptorEquivalence(polymorphic, maxDepth, maxDefinitions)
    private val leaves = ExampleLeaves(maxDepth, polymorphic, overrides, contextuals.classes)
    private val resolver = ElementResolver(maxDepth, overrides)
    private val omitted = overrides.omittedDefaults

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
     * one whose default shows a text of an omitted one, or any text when an omitted one cannot be read. The decodings
     * are taken from [budget]; once it is spent, the result is incomplete and the caller has to drop all of it.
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
        val known = decoded.filterValues { it.layers.isNotEmpty() }
        if (known.isEmpty()) return rejected
        if (clockChecked.addAll(known.keys)) awaitClockTick()
        val omittedValues = decoded.map { (name, stripped) -> omittedIn(schema.definitions.getValue(name), stripped, probe) }
        if (budget.isSpent) return emptyMap()
        val hidden = OmittedTexts(omittedValues.flatMap { it.orEmpty() }, polymorphic, resolver, isIncomplete = null in omittedValues)
        return rejected +
            known.mapValues { (name, stripped) ->
                val definition = schema.definitions.getValue(name)
                probe.shownByAll(stripped.occurrences, probe.constants(stripped.layers)).filter { (property, value) ->
                    isWritable(value) && !hidden.areIn(elementOf(definition, property), value)
                }
            }
    }

    private fun elementOf(
        definition: WalkedSchema.Definition,
        property: String,
    ): SerialDescriptor = definition.descriptor.getElementDescriptor(definition.descriptor.getElementIndex(property))

    /**
     * What the constructor gave to the properties of [definition] whose default the user left out, with their type, or
     * null when some of it cannot be read.
     */
    private fun omittedIn(
        definition: WalkedSchema.Definition,
        stripped: Stripped,
        probe: Probe<*>,
    ): List<Pair<SerialDescriptor, JsonElement>>? {
        val properties = omitted[definition.descriptor.serialName].orEmpty()
        if (stripped.layers.isNotEmpty()) {
            return stripped.layers.flatMap { it.decoded }.flatMap { decoded ->
                properties.mapNotNull { property -> decoded[property]?.let { elementOf(definition, property) to it } }
            }
        }
        // An object that is rejected without all its optional properties may be accepted without the omitted one.
        return properties.flatMap { property ->
            stripped.occurrences.flatMap { occurrence ->
                val decoded = probe.decode(listOf(occurrence), listOf(JsonObject(occurrence.value - property))) ?: return null
                decoded.mapNotNull { shown -> shown[property]?.let { elementOf(definition, property) to it } }
            }
        }
    }

    /** Adds the objects with optional properties in [value]; a [discriminator] tells which subclass [value] itself is. */
    private fun find(
        schema: WalkedSchema,
        name: String,
        value: JsonObject,
        path: List<String>,
        found: MutableMap<String, MutableList<Occurrence>>,
        discriminator: String? = null,
    ) {
        val definition = schema.definitions.getValue(name)
        val model = definition.model
        if (model is SchemaModel.OneOf) {
            val subclass = polymorphic.subclassOf(definition.descriptor, value)?.serialName
            val variant = model.mapping[subclass]?.let { schema.definitions.getValue(it).model } as? SchemaModel.Variant
            if (variant != null) find(schema, variant.ref, value, path, found, model.discriminator)
            return
        }
        if (model is SchemaModel.Alias) {
            findIn(schema, model.use.schema, value, path, found)
            return
        }
        if (definition.optionalElements.isNotEmpty()) {
            found.getOrPut(name) { ArrayList() } += Occurrence(definition, value, path, discriminator)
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
        private val discriminator: String?,
    ) {
        val stripped = JsonObject(value - definition.optionalElements.toSet())

        /** The serial name of the class where it is one of several subclasses, else null. */
        val subclass: JsonElement? = subclassIn(value)

        /** Whether [other], which has the type of the place where this one is, is an object of this class. */
        fun isSameClass(other: JsonObject): Boolean = subclassIn(other) == subclass

        private fun subclassIn(shown: JsonObject): JsonElement? = discriminator?.let(shown::get)
    }

    /**
     * The [occurrences] of one definition in [layers] that decode without their optional properties. There are none when
     * a layer is rejected that way, which [isRejected] tells when the example itself is accepted.
     */
    private class Stripped(
        val occurrences: List<Occurrence>,
        val layers: List<Layer>,
        val isRejected: Boolean = false,
    )

    /**
     * Some [occurrences] of one definition, none inside another one, so that they can change together, and what they are
     * [decoded] to without their optional properties.
     */
    private class Layer(
        val occurrences: List<Occurrence>,
        val decoded: List<JsonObject>,
    )

    private inner class Probe<T>(
        private val serializer: KSerializer<T>,
        private val root: JsonObject,
        private val budget: DecodingBudget,
    ) {
        private val rootSize = sizeOf(root)
        private val isAcceptedAsGiven by lazy { recode(root) != null }

        // What [isRejectionSeen] told, by the paths of the objects.
        private val rejectionSeen = HashMap<List<List<String>>, Boolean>()

        /** The [occurrences] of one definition without their optional properties, in layers by how many of them are around. */
        fun decodeStripped(occurrences: List<Occurrence>): Stripped {
            val layers =
                layersOf(occurrences) { it.path }.map { layer ->
                    val decoded = decode(layer, layer.map { it.stripped }) ?: return Stripped(occurrences, emptyList(), isAcceptedAsGiven)
                    Layer(layer, decoded)
                }
            return Stripped(occurrences, layers)
        }

        /** The constant defaults of a definition whose [layers] are the result of [decodeStripped]. */
        fun constants(layers: List<Layer>): Map<String, JsonElement> {
            val occurrences = layers.flatMap { it.occurrences }
            val definition = occurrences.first().definition
            val optional = definition.optionalElements.toSet()
            val decoded = layers.flatMap { it.decoded }
            var kept = decoded.first().filter { (name, value) -> name in optional && decoded.all { it[name] == value } }
            val seen = HashSet<JsonObject>()
            for (layer in layers) {
                // A layer of objects that all were in another one shows nothing new.
                if (!seen.addAll(layer.occurrences.map { it.value }) || kept.isEmpty()) continue
                kept =
                    ConstantDefaults(
                        definition.descriptor,
                        layer.occurrences.map { it.value },
                        layer.occurrences.map { it.stripped },
                        layer.decoded,
                        kept,
                        leaves,
                        equivalence,
                        budget,
                        { isAcceptedWithNulls(layer.occurrences, it) },
                    ) { decodeAny(layer.occurrences, it) }.find()
            }
            return kept
        }

        /**
         * Those of [defaults] that each of the [occurrences] gets while it keeps all other values of the example. One that
         * is rejected that way, or was encoded without the property, does not get them.
         */
        fun shownByAll(
            occurrences: List<Occurrence>,
            defaults: Map<String, JsonElement>,
        ): Map<String, JsonElement> {
            val shown =
                defaults.filter { (name, value) ->
                    occurrences.all { name in it.value } &&
                        comparedTogether(occurrences, name).all { holders ->
                            // Objects that are rejected together may be accepted alone. One that is rejected alone may be so
                            // because it gets another default.
                            isShown(holders, name, value)
                                ?: holders.distinctBy { it.value }.all { isShown(listOf(it), name, value) ?: false }
                        }
                }
            return if (budget.isSpent) emptyMap() else shown
        }

        /**
         * The groups of the [occurrences] to compare without the property [name]. An object inside that property of another
         * one goes away with it, so no group has both. One inside another property changes what the outer one is given, so
         * these are compared together and also layer by layer.
         */
        private fun comparedTogether(
            occurrences: List<Occurrence>,
            name: String,
        ): List<List<Occurrence>> = (layersOf(occurrences) { it.path + name } + layersOf(occurrences) { it.path }).distinct()

        /** The [occurrences] by how many of the places that [placeOf] gives for them they are in, the outer ones first. */
        private fun layersOf(
            occurrences: List<Occurrence>,
            placeOf: (Occurrence) -> List<String>,
        ): List<List<Occurrence>> {
            val places = occurrences.mapTo(HashSet(), placeOf)
            val byDepth = occurrences.groupBy { found -> (0..found.path.size).count { found.path.subList(0, it) in places } }
            return byDepth.toSortedMap().values.toList()
        }

        /**
         * Whether the [holders] without the property [name] become what they are with [value] in it, or null when one is
         * rejected or does not come out as itself, because one that is lost both ways would look the same. The default is
         * computed beside all other values of the example here, which no other decoding may have had together, so the
         * holders are also decoded without each of their contextual values, and without those that are equal, as
         * [ExampleLeaves.missingTogether] tells, and it is not shown when that is rejected.
         */
        private fun isShown(
            holders: List<Occurrence>,
            name: String,
            value: JsonElement,
        ): Boolean? {
            fun with(change: (JsonObject) -> JsonObject): JsonObject = changedAll(root, holders.map { it.path to change }, 0) as JsonObject

            val without = with { JsonObject(it - name) }
            val decoded = recode(without) ?: return null
            val expected = with { JsonObject(it + (name to value)) }
            if (decoded != expected) {
                objectsAt(holders, without, decoded) ?: return null
                // Decoded as well, as a set merges items that become equal. Nothing is computed in it, so it needs no other look.
                val recoded = recode(expected) ?: return false
                objectsAt(holders, expected, recoded) ?: return null
                if (decoded != recoded) return false
            }
            val contextual = leaves.contextualsOf(holders.first().definition.descriptor)
            val read = leaves.missingTogether(contextual, holders.map { it.value })
            return read.all { missing -> isAcceptedWithNulls(holders, with { JsonObject(it - name + missing.associateWith { JsonNull }) }) }
        }

        /**
         * What each of the [occurrences] becomes when the example goes through its class with [values] in their places, or
         * null when one is rejected or does not come out as itself, or the budget is spent.
         */
        fun decode(
            occurrences: List<Occurrence>,
            values: List<JsonObject>,
        ): List<JsonObject>? = decodeAny(occurrences, values)?.takeIf { it.isComplete }?.output?.map { it as JsonObject }

        /**
         * Like [decode], but with all objects that were seen when one is rejected or does not come out as itself. Such a
         * one may hide what the others become, and a set may have dropped it because its class calls it equal to one that
         * was given otherwise, so each of a few values is then decoded without the others, in all of the places. Every
         * decoding that was accepted on the way is in [DecodedObjects.accepted], also when the whole is not complete.
         */
        private fun decodeAny(
            occurrences: List<Occurrence>,
            values: List<JsonObject>,
        ): DecodedObjects? {
            val together = decodeTogether(occurrences, values)
            val different = values.distinct()
            if (together?.isComplete == true || different.size !in 2..MAX_ALONE) return together
            val alone = different.associateWith { value -> decodeTogether(occurrences, values.map { value }) }
            val shown = values.mapNotNull { value -> alone[value]?.takeIf { it.isComplete }?.output?.first() }
            if (together != null && shown.size == values.size) {
                // What each of them became is known now, so the objects together count in place of the decoding that lost one.
                val whole = DecodedObjects(together.input, JsonArray(shown))
                return DecodedObjects(whole.input, whole.output, parts = alone.values.filterNotNull() + whole)
            }
            val accepted = (alone.values + together).filterNotNull()
            return DecodedObjects(JsonArray(values), JsonArray(accepted.flatMap { it.output }), isComplete = false, parts = accepted)
        }

        private fun decodeTogether(
            occurrences: List<Occurrence>,
            values: List<JsonObject>,
        ): DecodedObjects? {
            val input = placed(occurrences, values)
            val output = recode(input) ?: return null
            val shown = objectsAt(occurrences, input, output)
            val left = shown ?: objectsAnywhere(occurrences, output, input)
            return DecodedObjects(JsonArray(values), JsonArray(left), isComplete = shown != null)
        }

        /** The example with [values] in the places of the [occurrences]. */
        private fun placed(
            occurrences: List<Occurrence>,
            values: List<JsonObject>,
        ): JsonObject = changedAll(root, occurrences.zip(values) { occurrence, value -> occurrence.path to { value } }, 0) as JsonObject

        /**
         * Whether the example is accepted with [values] in the places of the [occurrences], in which a contextual value
         * may be null; false when the budget is spent. What it is decoded to is not written, which needs that value.
         */
        private fun isAcceptedWithNulls(
            occurrences: List<Occurrence>,
            values: List<JsonObject>,
        ): Boolean = isAcceptedWithNulls(occurrences, placed(occurrences, values))

        /**
         * Whether [input], other JSON of the example in which a contextual value of the [occurrences] may be null, is
         * accepted. It counts as rejected where that tells nothing, because a rejected object does not fail the decoding.
         */
        private fun isAcceptedWithNulls(
            occurrences: List<Occurrence>,
            input: JsonObject,
        ): Boolean = isRejectionSeen(occurrences) && isDecodedWithNulls(input)

        /**
         * Whether the example is rejected when the objects at the [occurrences] lack their contextual values, which they
         * require. A serializer that skips or replaces what it cannot decode accepts it, and would hide in the same way
         * that a default failed to read a value that is null. The objects of each place, such as the items of one list,
         * are asked without the others, which stay as they are: a place that rejects would answer for one that skips.
         */
        private fun isRejectionSeen(occurrences: List<Occurrence>): Boolean =
            rejectionSeen.getOrPut(occurrences.map { it.path }) {
                val required = leaves.contextualsOf(occurrences.first().definition.descriptor).keys
                val places = occurrences.groupBy { withoutIndices(it.path, root) }.values
                required.isEmpty() ||
                    places.all { place ->
                        val lacking = changedAll(root, place.map { it.path to { value: JsonObject -> JsonObject(value - required) } }, 0)
                        !isDecodedWithNulls(lacking as JsonObject)
                    }
            }

        private fun isDecodedWithNulls(input: JsonObject): Boolean {
            if (!budget.spend(rootSize)) return false
            return attemptChanged { contextuals.format.decodeFromJsonElement(serializer, input) } != null
        }

        /** The JSON of what [input] is decoded to, or null when it is rejected or the budget is spent. */
        private fun recode(input: JsonObject): JsonElement? {
            if (!budget.spend(rootSize)) return null
            return attemptChanged { json.encodeToJsonElement(serializer, json.decodeFromJsonElement(serializer, input)) }
        }

        /** What each of the [occurrences] in [input] is in [output], or null when one did not come out as itself. */
        private fun objectsAt(
            occurrences: List<Occurrence>,
            input: JsonElement,
            output: JsonElement,
        ): List<JsonObject>? {
            val found = RoundTrip(root, input, output).objectsAt(occurrences.map { it.path })
            return occurrences.map { found[it.path]?.takeIf(it::isSameClass) ?: return null }
        }

        /** All objects of the class where the [occurrences] are, in whatever order and number they are left. */
        private fun objectsAnywhere(
            occurrences: List<Occurrence>,
            output: JsonElement,
            input: JsonElement,
        ): List<JsonObject> =
            occurrences
                .groupBy { withoutIndices(it.path, input) to it.subclass }
                .flatMap { (place, found) ->
                    place.first
                        .fold(listOf(output)) { values, key -> values.flatMap { childrenAt(it, key) } }
                        .filterIsInstance<JsonObject>()
                        .filter(found.first()::isSameClass)
                }

        /** The keys of [path], with null for each index of an array in [input]. */
        private fun withoutIndices(
            path: List<String>,
            input: JsonElement,
        ): List<String?> {
            var source = input
            return path.map { key ->
                val from = source
                source = if (from is JsonArray) from[key.toInt()] else (from as JsonObject).getValue(key)
                key.takeIf { from !is JsonArray }
            }
        }

        private fun childrenAt(
            value: JsonElement,
            key: String?,
        ): List<JsonElement> = if (key == null) (value as? JsonArray).orEmpty() else listOfNotNull((value as? JsonObject)?.get(key))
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

    /**
     * [element], which is at [depth] of the paths in [changes], with each change applied to the object at the end of its
     * path. The inner ones go first, as an object may be inside another one of its class.
     */
    private fun changedAll(
        element: JsonElement,
        changes: List<Pair<List<String>, (JsonObject) -> JsonObject>>,
        depth: Int,
    ): JsonElement {
        val (here, inside) = changes.partition { (path, _) -> path.size == depth }
        val byKey = inside.groupBy { (path, _) -> path[depth] }

        fun next(
            key: String,
            child: JsonElement,
        ): JsonElement = byKey[key]?.let { changedAll(child, it, depth + 1) } ?: child
        val changed =
            when {
                byKey.isEmpty() -> element
                element is JsonArray -> JsonArray(element.mapIndexed { index, item -> next(index.toString(), item) })
                element is JsonObject -> JsonObject(element.mapValues { (key, child) -> next(key, child) })
                else -> element
            }
        return here.fold(changed) { result, (_, change) -> change(result as JsonObject) }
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

    /** Like [attempt], for a [block] that decodes other values than those of the example. */
    private fun <T> attemptChanged(block: () -> T): T? =
        try {
            attempt(block)
        } catch (ignored: ExceptionInInitializerError) {
            // A made-up value may be the first to need a class that cannot be initialized here, such as one that reads the
            // environment.
            null
        } catch (ignored: NoClassDefFoundError) {
            // The same class once more. Other linkage errors tell of an incompatible version and are not hidden.
            null
        } catch (ignored: StackOverflowError) {
            // Or it lets a constructor call itself without end.
            null
        }

    internal companion object {
        /** Longest JSON of a default value that is written into a document. */
        const val MAX_DEFAULT_LENGTH = 4096

        /** Bounds the decodings of the objects of a set one by one. */
        private const val MAX_ALONE = 16
    }
}
