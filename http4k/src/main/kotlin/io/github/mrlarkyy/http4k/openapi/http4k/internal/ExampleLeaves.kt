package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.reflect.KClass

/**
 * Finds the [ExampleLeaf]s of a value and what to change them to. Their number follows the type and the depth of the
 * value, not its size. A place that cannot be read or is deeper than [maxDepth] is a leaf without variants.
 *
 * @param contextuals the classes that have a contextual serializer.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ExampleLeaves(
    private val maxDepth: Int,
    private val polymorphic: PolymorphicDescriptors,
    overrides: SchemaOverrides,
    private val contextuals: Set<KClass<*>>,
) {
    private val resolver = ElementResolver(maxDepth, overrides)
    private val samples = ExampleSamples(polymorphic, resolver)

    /** The leaves of element [index] of the class [type] in all [objects], with paths that start at the array of these. */
    fun of(
        type: SerialDescriptor,
        index: Int,
        objects: List<JsonObject>,
    ): List<ExampleLeaf> = ofElement(type, index, objects, listOf(ExampleLeaf.Step.Each), 0)

    private fun ofElement(
        type: SerialDescriptor,
        index: Int,
        objects: List<JsonObject>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
    ): List<ExampleLeaf> {
        val name = type.getElementName(index)
        val element = type.getElementDescriptor(index)
        val given = objects.mapNotNull { it[name] }
        val inProperty = path + ExampleLeaf.Step.Property(name)
        val isFollowed = depth == 0 && given.size == objects.size && contextualClass(type, index) != null
        val scalar = if (isFollowed) ofContextual(given, inProperty) else null
        val leaves = scalar?.let(::listOf) ?: ofValues(element, given, inProperty, depth + 1)
        if (given.size == objects.size) return leaves
        // The property is left out of the JSON while it has its default.
        val added =
            fills(samples.groupsOf(element)) { value, sample ->
                if (value !is JsonObject || name in value) value else JsonObject(value + (name to sample))
            }
        // Null stands for a property that the output leaves out too. The leaves of the given values answer for those.
        val absent =
            ExampleLeaf(
                path,
                fills = added,
                filled = inProperty,
                type = held(element),
                isCollection = isCollection(element),
                owns = { it !in given },
            ) { if (it is JsonObject) listOf(it[name]) else emptyList() }
        return leaves + absent
    }

    /**
     * The classes of the contextual properties of [type], by property, whose values are followed although their
     * descriptor does not say what they look like: the required, non-null ones of a class in [contextuals]. Only those of
     * the objects that are judged, as a default can read a value further inside behind a `?.`, which accepts that it is
     * missing.
     */
    fun contextualsOf(type: SerialDescriptor): Map<String, KClass<*>> =
        (0 until type.elementsCount)
            .mapNotNull { index -> contextualClass(type, index)?.let { type.getElementName(index) to it } }
            .toMap()

    /**
     * The groups of the contextual properties [classes], which [contextualsOf] gave, to put null in place of, each group
     * at once: every property alone, and those of one class that have the same value in one of the [objects]. A default
     * may read a value only when it equals another one, which a single null never meets, as it makes them differ.
     */
    fun missingTogether(
        classes: Map<String, KClass<*>>,
        objects: List<JsonObject>,
    ): List<Set<String>> {
        val alone = classes.keys.map(::setOf)
        val ofOneClass = classes.keys.groupBy(classes::getValue).values
        if (ofOneClass.size == classes.size) return alone
        val alike =
            objects.flatMapTo(LinkedHashSet()) { value ->
                ofOneClass.flatMap { names -> names.groupBy(value::get).values }.filter { it.size > 1 }.map { it.toSet() }
            }
        return alone + alike
    }

    private fun contextualClass(
        type: SerialDescriptor,
        index: Int,
    ): KClass<*>? {
        val element = type.getElementDescriptor(index)
        if (type.isElementOptional(index) || element.isNullable || element.kind != SerialKind.CONTEXTUAL) return null
        return element.capturedKClass?.takeIf { it in contextuals && resolver.overrideOf(element) != null }
    }

    /** The leaf of the [values] of a contextual property when all of them are written as scalars, else null. */
    private fun ofContextual(
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
    ): ExampleLeaf? =
        ScalarTextVariants.changesOf(values)?.let { changes ->
            ExampleLeaf(path, changes, observed = ScalarTextVariants::observed)
        }

    /** The leaves of [values], which are all at [path] and described by [descriptor]. */
    private fun ofValues(
        descriptor: SerialDescriptor,
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
    ): List<ExampleLeaf> {
        val resolved = resolver.resolve(descriptor)
        // The descriptor of an overridden type does not say what its JSON looks like.
        if (resolved.override != null) return unreadable(path)
        val type = resolved.descriptor
        // Nor does that of a type argument that the compiler dropped, whose value may even be written as `{}`.
        if (type.isUnknownType()) return unreadable(path)
        val present = values.filter { it !is JsonNull }
        val leaves = ArrayList<ExampleLeaf>()
        if (present.size < values.size) {
            val filled = fills(samples.groupsOf(type)) { value, sample -> if (value is JsonNull) sample else value }
            leaves +=
                ExampleLeaf(
                    path,
                    finite = isFinite(type),
                    fills = filled,
                    type = held(type),
                    isCollection = isCollection(type),
                    owns = { it == true },
                ) { listOf(it is JsonNull) }
        }
        if (present.isEmpty()) return leaves
        if (resolved.nullable) {
            leaves += ExampleLeaf(path, listOf({ _ -> JsonNull }), combines = false, owns = { it == false }) { listOf(it is JsonNull) }
        }
        leaves +=
            when (type.kind) {
                is PrimitiveKind, SerialKind.ENUM -> listOf(ExampleLeaf(path, scalars(type, present), isFinite(type)))
                StructureKind.LIST -> ofLists(type, present, path, depth)
                StructureKind.MAP -> ofMaps(type, present, path, depth)
                is PolymorphicKind -> ofSubclasses(type, present, path, depth)
                StructureKind.CLASS, StructureKind.OBJECT -> ofObjects(type, present, path, depth)
                else -> unreadable(path)
            }
        return leaves
    }

    private fun unreadable(path: List<ExampleLeaf.Step>): List<ExampleLeaf> = listOf(ExampleLeaf(path, readable = false))

    /** For each of the [groups] of samples the changes that put one of them in a place, which [put] does. */
    private fun fills(
        groups: List<List<JsonElement>>,
        put: (JsonElement, JsonElement) -> JsonElement,
    ): List<List<(JsonElement) -> JsonElement>> = groups.map { group -> group.map { sample -> { value -> put(value, sample) } } }

    private fun ofObjects(
        type: SerialDescriptor,
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
        discriminator: String? = null,
    ): List<ExampleLeaf> {
        val objects = values.filterIsInstance<JsonObject>()
        if (depth > maxDepth || objects.size != values.size) return unreadable(path)
        // A serializer that writes other properties than its descriptor has.
        val hasUndeclared =
            objects.any { value ->
                value.keys.any { it != discriminator && type.getElementIndex(it) == CompositeDecoder.UNKNOWN_NAME }
            }
        if (hasUndeclared) return unreadable(path)
        return (0 until type.elementsCount).flatMap { ofElement(type, it, objects, path, depth) }
    }

    private fun ofSubclasses(
        base: SerialDescriptor,
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
    ): List<ExampleLeaf> {
        val discriminator = polymorphic.discriminator(base)

        fun serialNameOf(value: JsonElement): String? = ((value as? JsonObject)?.get(discriminator) as? JsonPrimitive)?.content

        val subclasses = polymorphic.subclasses(base).associateBy { it.serialName }
        val groups = values.groupBy(::serialNameOf)
        if (!subclasses.keys.containsAll(groups.keys)) return unreadable(path)
        val sampled = samples.groupsOf(base)
        val others = sampled.map { group -> group.filter { sample -> groups.keys.any { it != serialNameOf(sample) } } }
        val replaced = fills(others) { value, sample -> if (value is JsonNull) value else sample }
        val subclass = ExampleLeaf(path, finite = subclasses.size == 1, fills = replaced, type = base) { listOfNotNull(serialNameOf(it)) }
        // Two subclasses that the example has would each be seen to go away, which hides that no other one was tried.
        val untried = if (sampled.isEmpty() && subclasses.size > groups.size) unreadable(path) else emptyList()
        return untried + subclass +
            groups.flatMap { (serialName, group) ->
                val chosen = subclasses.getValue(serialName.orEmpty())
                val step = ExampleLeaf.Step.Subclass(discriminator, chosen.serialName)
                ofObjects(chosen, group, path + step, depth, discriminator)
            }
    }

    private fun ofLists(
        type: SerialDescriptor,
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
    ): List<ExampleLeaf> {
        val lists = values.filterIsInstance<JsonArray>()
        if (depth > maxDepth || lists.size != values.size) return unreadable(path)
        val items = lists.flatten()
        if (items.isEmpty()) return listOf(emptyCollection(type, path))
        val item = type.getElementDescriptor(0)

        fun grown(
            list: JsonElement,
            change: (JsonElement) -> JsonElement,
        ): JsonElement = if (list is JsonArray && list.isNotEmpty()) JsonArray(list + listOf(change(list.last()))) else list

        // The copy of the last item is changed because a set would drop an equal one.
        val entries = entryChanges(item, depth + 1)
        val growth =
            CollectionGrowth(
                ways = listOf(::grown),
                entries = entries,
                inFront =
                    listOf(
                        { list -> if (list is JsonArray) JsonArray(list.takeLast(1) + list) else list },
                        // Where no item may occur twice.
                        { list -> if (list is JsonArray) JsonArray(list.takeLast(1) + list.dropLast(1)) else list },
                    ),
                isFull = lists.any { holdsEvery(item, it) },
            )
        val sizes =
            listOf<(JsonElement) -> JsonElement>(
                { list -> grown(list, entries.first()) },
                { list -> if (list is JsonArray) JsonArray(list.dropLast(1)) else list },
                { list -> if (list is JsonArray) JsonArray(emptyList()) else list },
            ) + evenSizes(lists) { JsonArray(it.take(1)) }
        val sampled = if (lists.any { it.isEmpty() }) samples.groupsOf(type) else null
        val known = items.lastOrNull { it !is JsonNull } ?: JsonNull
        return ofSizes(type, path, sizes, sampled, listOf(JsonArray(listOf(known))), known is JsonNull, growth) +
            ofValues(item, items, path + ExampleLeaf.Step.Each, depth + 1)
    }

    /** Whether [list] has every value that there is of the type [item], an enum or a `Boolean`, so that a set of them cannot grow. */
    private fun holdsEvery(
        item: SerialDescriptor,
        list: JsonArray,
    ): Boolean {
        val resolved = resolver.resolve(item)
        if (list.isEmpty() || resolved.override != null || !isFinite(resolved.descriptor)) return false
        val others = scalars(resolved.descriptor, list).map { it(JsonPrimitive("")) }
        return list.containsAll(others) && (!resolved.nullable || JsonNull in list)
    }

    /**
     * The changes of the copy of an entry of the type [descriptor] to try in turn for one more entry. All of its
     * properties change first, as a default may compare the entries by any of them, and then only those that have as many
     * changes, as some may have to stay the same.
     */
    private fun entryChanges(
        descriptor: SerialDescriptor,
        depth: Int,
    ): List<(JsonElement) -> JsonElement> =
        (0 until MAX_GROWTHS).map { variant -> { value: JsonElement -> changed(descriptor, value, depth, variant, isRepeated = true) } } +
            (1 until MAX_GROWTHS).map { variant -> { value: JsonElement -> changed(descriptor, value, depth, variant) } }

    /**
     * The leaves for the size of collections of [type] of which some have an entry, by the changes [sizes]. When others
     * are empty, there are [sampled] groups for these, and the [known] ones with an entry of the example, which may be
     * [ofNull]. What [growth] tells is tried when none of [sizes] is larger and accepted, and for the order.
     */
    private fun ofSizes(
        type: SerialDescriptor,
        path: List<ExampleLeaf.Step>,
        sizes: List<(JsonElement) -> JsonElement>,
        sampled: List<List<JsonElement>>?,
        known: List<JsonElement>,
        ofNull: Boolean,
        growth: CollectionGrowth,
    ): List<ExampleLeaf> {
        val groups =
            when {
                sampled == null -> null

                sampled.size != 1 -> listOf(known) + sampled

                // Only the first accepted one of a group is looked into, and there is nothing in a null.
                ofNull -> listOf((sampled.single() + known).distinct())

                else -> listOf((known + sampled.single()).distinct())
            }
        val filled = groups?.let(::fillsOfEmpty)
        val leaf =
            ExampleLeaf(
                path,
                sizes,
                combines = false,
                fills = filled,
                type = held(type),
                isCollection = true,
                observed = ::sizesOf,
                growth = growth,
            )
        // The other changes of the size would hide that nothing but the known entry was tried in the empty ones.
        return if (sampled?.isEmpty() == true) unreadable(path) + leaf else listOf(leaf)
    }

    /**
     * One more change of the size of [collections], which cuts them to one entry with [cut]; the empty ones are filled by
     * [ofSizes]. The usual changes move all sizes alike, so a size may stay in sight when one of them is rejected, and
     * the entries that are left may still differ. None when the usual ones already leave one entry.
     */
    private inline fun <reified T : JsonElement> evenSizes(
        collections: List<T>,
        crossinline cut: (T) -> T,
    ): List<(JsonElement) -> JsonElement> {
        val sizes = collections.mapTo(HashSet()) { sizeOf(it) ?: 0 }
        if (sizes.size == 1 && sizes.single() <= 2) return emptyList()
        return listOf({ value -> if (value is T) cut(value) else value })
    }

    /** Puts one of the collections in [groups], which have one entry, in place of the empty ones. */
    private fun fillsOfEmpty(groups: List<List<JsonElement>>): List<List<(JsonElement) -> JsonElement>> =
        fills(groups) { value, filled -> if (sizeOf(value) == 0) filled else value }

    private fun ofMaps(
        type: SerialDescriptor,
        values: List<JsonElement>,
        path: List<ExampleLeaf.Step>,
        depth: Int,
    ): List<ExampleLeaf> {
        val maps = values.filterIsInstance<JsonObject>()
        if (depth > maxDepth || maps.size != values.size) return unreadable(path)
        val entries = maps.flatMap { it.values }
        if (entries.isEmpty()) return listOf(emptyCollection(type, path))
        val resolvedKey = resolver.resolve(type.getElementDescriptor(0))
        val key = resolvedKey.descriptor
        val keys = if (resolvedKey.override != null) emptyList() else scalars(key, maps.flatMap { map -> map.keys.map(::JsonPrimitive) })

        // Each copy of the last entry is changed, because a default may fall back to what that one has.
        fun grown(
            map: JsonObject,
            most: Int,
        ): JsonObject {
            val last = map.keys.lastOrNull() ?: return map
            val others = keys.map { renamed(last, it) }.distinct()
            val added = others.filter { it !in map }.take(most)
            if (added.isEmpty()) return map
            val entry = changed(type.getElementDescriptor(1), map.getValue(last), depth + 1)
            return JsonObject(map + added.associateWith { entry })
        }

        // A default may ask for any one of a few keys, so all that are free are added first.
        val hasFewKeys = isFinite(key)
        val growths =
            (if (hasFewKeys) listOf(Int.MAX_VALUE, 1) else listOf(1)).map { most ->
                { map: JsonElement -> if (map is JsonObject) grown(map, most) else map }
            }
        val sizes =
            growths +
                listOf<(JsonElement) -> JsonElement>(
                    { map -> if (map is JsonObject && map.isNotEmpty()) JsonObject(map - map.keys.last()) else map },
                    { map -> if (map is JsonObject) JsonObject(emptyMap()) else map },
                ) + evenSizes(maps, ::firstEntry)
        // Under a key of the example, as a made-up one may be rejected.
        val pairs = maps.flatMap { it.toList() }
        val (knownKey, known) = pairs.lastOrNull { (_, value) -> value !is JsonNull } ?: pairs.last()

        fun knownWith(value: JsonElement): JsonObject = JsonObject(mapOf(knownKey to value))

        val sampled =
            if (maps.any { it.isEmpty() }) {
                samples.groupsOf(type).map { group ->
                    group.filterIsInstance<JsonObject>().map { if (hasFewKeys) it else knownWith(it.values.first()) }.distinct()
                }
            } else {
                null
            }
        // Only the first accepted one is looked into, so the one with all of a few keys comes first.
        val everyKey = if (hasFewKeys) (keys.map { renamed(knownKey, it) } + knownKey).distinct() else listOf(knownKey)
        val knownMaps = listOf(JsonObject(everyKey.associateWith { known }), knownWith(known)).distinct()
        val renames =
            keys.map { change ->
                { map: JsonElement -> if (map is JsonObject) JsonObject(map.mapKeys { renamed(it.key, change) }) else map }
            }
        val names =
            if (resolvedKey.override != null) {
                unreadable(path)
            } else {
                listOf(ExampleLeaf(path, renames, hasFewKeys) { (it as? JsonObject)?.keys.orEmpty() })
            }
        // Where a map has every one of a few keys, none can be larger than the largest.
        val isFull = hasFewKeys && maps.any { map -> map.isNotEmpty() && keys.all { renamed("", it) in map } }

        // With the key that [rename] makes of the last one, which a full map has already: there the last entry changes alone.
        fun withKey(
            map: JsonElement,
            rename: (JsonElement) -> JsonElement,
            change: (JsonElement) -> JsonElement,
        ): JsonElement {
            val last = (map as? JsonObject)?.keys?.lastOrNull() ?: return map
            val other = renamed(last, rename)
            return if (other in map && !isFull) map else JsonObject(map + (other to change(map.getValue(last))))
        }

        val renamings = if (isFull) listOf({ key: JsonElement -> key }) else keys
        val growth =
            CollectionGrowth(
                ways = renamings.map { rename -> { map, change -> withKey(map, rename, change) } },
                entries = entryChanges(type.getElementDescriptor(1), depth + 1),
                inFront = listOf({ map -> if (map is JsonObject) lastInFront(map) else map }),
                isFull = isFull,
            )
        return ofSizes(type, path, sizes, sampled, knownMaps, known is JsonNull, growth) +
            names +
            ofValues(type.getElementDescriptor(1), entries, path + ExampleLeaf.Step.Each, depth + 1)
    }

    private fun firstEntry(map: JsonObject): JsonObject = JsonObject(map.entries.take(1).associate { it.toPair() })

    private fun lastInFront(map: JsonObject): JsonObject = JsonObject(map.toList().takeLast(1).toMap() + map)

    private fun renamed(
        key: String,
        change: (JsonElement) -> JsonElement,
    ): String = (change(JsonPrimitive(key)) as JsonPrimitive).content

    private fun emptyCollection(
        type: SerialDescriptor,
        path: List<ExampleLeaf.Step>,
    ): ExampleLeaf =
        ExampleLeaf(path, fills = fillsOfEmpty(samples.groupsOf(type)), type = held(type), isCollection = true, observed = ::sizesOf)

    /**
     * The type of [element], or of its entries when it is a collection, as a sample of that has one entry of the type.
     * Null for a collection of collections: its sample has an empty one, so nothing of the innermost type is put in.
     */
    private fun held(element: SerialDescriptor): SerialDescriptor? {
        val type = resolver.resolve(element).descriptor
        val entry = resolver.entryOf(type) ?: return type
        return entry.takeIf { resolver.entryOf(it) == null }
    }

    private fun isCollection(element: SerialDescriptor): Boolean = resolver.entryOf(resolver.resolve(element).descriptor) != null

    private fun sizesOf(collection: JsonElement): List<Int> = listOfNotNull(sizeOf(collection))

    private fun sizeOf(collection: JsonElement): Int? =
        when (collection) {
            is JsonArray -> collection.size
            is JsonObject -> collection.size
            else -> null
        }

    // Another value of the same size, with the change number [variant] of each leaf that has one. Those with fewer changes
    // stay, unless these are repeated.
    private fun changed(
        descriptor: SerialDescriptor,
        value: JsonElement,
        depth: Int,
        variant: Int = 0,
        isRepeated: Boolean = false,
    ): JsonElement =
        ofValues(descriptor, listOf(value), emptyList(), depth)
            .filter { it.combines && it.variants.isNotEmpty() }
            .fold(value) { result, leaf ->
                val index = if (isRepeated) variant % leaf.variants.size else variant
                leaf.variants.getOrNull(index)?.let { leaf.change(result, it) } ?: result
            }

    private fun isFinite(type: SerialDescriptor): Boolean = type.kind == PrimitiveKind.BOOLEAN || type.kind == SerialKind.ENUM

    /** Changes of scalars of [type] that each differ for at least one of [present], the values there are. */
    private fun scalars(
        type: SerialDescriptor,
        present: List<JsonElement>,
    ): List<(JsonElement) -> JsonElement> {
        val changes: List<(JsonPrimitive) -> JsonPrimitive> =
            when (type.kind) {
                PrimitiveKind.STRING -> {
                    TextVariants.ALL.map { change -> { value -> JsonPrimitive(change(value.content)) } }
                }

                PrimitiveKind.CHAR -> {
                    listOf({ _ -> JsonPrimitive("x") }, { value -> JsonPrimitive(TextVariants.rotated(value.content)) })
                }

                PrimitiveKind.BOOLEAN, SerialKind.ENUM -> {
                    samples
                        .groupsOf(type)
                        .flatten()
                        .filterIsInstance<JsonPrimitive>()
                        .filter { sample -> present.any { (it as? JsonPrimitive)?.content != sample.content } }
                        .map { sample -> { _ -> sample } }
                }

                // No large ones, because constructors allocate by them. One is for neighbours that have to be positive:
                // adding one to 1 and 2 leaves a 2, and taking one away is rejected.
                else -> {
                    listOf(
                        { value -> increased(value, 1) },
                        { value -> increased(value, -1) },
                        { _ -> JsonPrimitive(0) },
                        { value -> number(TextVariants.rotated(value.content)) ?: value },
                        { _ -> JsonPrimitive(1) },
                    )
                }
            }
        return changes.map { change -> { value -> if (value is JsonPrimitive && value !is JsonNull) change(value) else value } }
    }

    private fun increased(
        value: JsonPrimitive,
        by: Int,
    ): JsonPrimitive {
        val whole = value.content.toLongOrNull()
        if (whole != null) return JsonPrimitive(whole + by)
        return value.content.toDoubleOrNull()?.let { JsonPrimitive(it + by) } ?: value
    }

    private fun number(text: String): JsonPrimitive? {
        val number: Number? = text.toLongOrNull() ?: text.toDoubleOrNull()
        return number?.let(::JsonPrimitive)
    }

    private companion object {
        // Beyond the changes of [TextVariants.ALL] for one more item, a check is unlikely to accept another.
        const val MAX_GROWTHS = 24
    }
}
