package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Follows objects of the JSON [input] to what they became in [output], the JSON of what [input] was decoded to. A
 * serializer may skip or replace what it cannot decode, and a set drops an object that its class calls equal to another.
 */
internal class RoundTrip(
    private val input: JsonElement,
    private val output: JsonElement,
) {
    /**
     * What each object at one of the [paths] in the input became, by path. An object is absent unless it came out as
     * itself: with every value that it was given, and merged with none but those that were given the same.
     */
    fun objectsAt(paths: List<List<String>>): Map<List<String>, JsonObject> {
        val found = HashMap<List<String>, JsonObject>()
        follow(input, output, paths, 0, found)
        return found
    }

    /** Adds to [found] the objects at those of the [paths] that lead through [given], which became [shown], at [depth]. */
    private fun follow(
        given: JsonElement,
        shown: JsonElement,
        paths: List<List<String>>,
        depth: Int,
        found: MutableMap<List<String>, JsonObject>,
    ) {
        val (here, inside) = paths.partition { it.size == depth }
        if (here.isNotEmpty() && shown is JsonObject && isKept(given, shown)) here.associateWithTo(found) { shown }
        if (inside.isEmpty()) return
        val byKey = inside.groupBy { it[depth] }
        if (given is JsonArray && shown is JsonArray) {
            val items = itemsOf(given, shown) ?: return
            byKey.forEach { (key, next) -> follow(given[key.toInt()], items[key.toInt()], next, depth + 1, found) }
        } else if (given is JsonObject && shown is JsonObject) {
            byKey.forEach { (key, next) -> shown[key]?.let { follow(given.getValue(key), it, next, depth + 1, found) } }
        }
    }

    /** What each item of [given] became in [shown], or null when it is not known because some are missing. */
    private fun itemsOf(
        given: JsonArray,
        shown: JsonArray,
    ): List<JsonElement>? {
        val different = differentItems(given, shown) ?: return null
        val isInOrder = different.indices.all { isKept(different[it], shown[it]) }
        val items = if (isInOrder) shown else reordered(different, shown) ?: shown
        if (different.size == given.size) return items
        val byItem = different.zip(items).toMap()
        return given.map(byItem::getValue)
    }

    /** The items of [given] without repeated ones when a set merged these to get [shown]; null when others are missing. */
    private fun differentItems(
        given: JsonArray,
        shown: JsonArray,
    ): List<JsonElement>? {
        if (given.size == shown.size) return given
        return given.distinct().takeIf { it.size == shown.size && shown.distinct().size == shown.size }
    }

    /**
     * The items of [shown] in the order of [given], for a set that has no order of its own. Null when they cannot be told
     * by the properties of the first given one.
     */
    private fun reordered(
        given: List<JsonElement>,
        shown: JsonArray,
    ): List<JsonElement>? {
        val names = (given.firstOrNull() as? JsonObject)?.keys.orEmpty()
        val byGiven = shown.associateBy { if (it is JsonObject) JsonObject(it.filterKeys(names::contains)) else it }
        if (byGiven.size != shown.size || given.distinct().size != given.size) return null
        return given.map { byGiven[it] ?: return null }
    }

    /**
     * Whether [shown] has all that is [given]. It may have more, which the constructors added, and lack a property that is
     * not written while it has its default.
     */
    private fun isKept(
        given: JsonElement,
        shown: JsonElement,
    ): Boolean =
        when {
            given is JsonObject && shown is JsonObject -> {
                given.all { (name, value) -> shown[name]?.let { isKept(value, it) } ?: true }
            }

            given is JsonArray && shown is JsonArray -> {
                val different = differentItems(given, shown)
                different != null && (different.indices.all { isKept(different[it], shown[it]) } || reordered(different, shown) != null)
            }

            given is JsonPrimitive && shown is JsonPrimitive -> {
                given == shown || isSameNumber(given, shown)
            }

            else -> {
                false
            }
        }

    /** Whether both are one number in two notations, such as `1` and `1.0`, or rounded to a `Float`. */
    private fun isSameNumber(
        given: JsonPrimitive,
        shown: JsonPrimitive,
    ): Boolean {
        if (given.isString || shown.isString) return false
        if (given.content.toLongOrNull() != null && shown.content.toLongOrNull() != null) return given.content == shown.content
        val number = given.content.toFloatOrNull() ?: return false
        return number == shown.content.toFloatOrNull()
    }
}
