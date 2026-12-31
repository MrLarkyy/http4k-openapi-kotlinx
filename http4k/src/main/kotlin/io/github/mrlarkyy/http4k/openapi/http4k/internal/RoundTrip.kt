package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Follows objects of the JSON [input] to what they became in [output], the JSON of what [input] was decoded to. A
 * serializer may skip or replace what it cannot decode, and a set drops an object that its class calls equal to another.
 *
 * @param example what [input] was made from by changing some of its values.
 */
internal class RoundTrip(
    private val example: JsonElement,
    private val input: JsonElement,
    private val output: JsonElement,
) {
    /**
     * What each object at one of the [paths] in the input became, by path. An object is absent unless it came out as
     * itself: with every value that it was given, and merged with none but those that were given the same.
     */
    fun objectsAt(paths: List<List<String>>): Map<List<String>, JsonObject> {
        val found = HashMap<List<String>, JsonObject>()
        follow(example, input, output, paths, 0, found)
        return found
    }

    /**
     * Adds to [found] the objects at those of the [paths] that lead through [given], which became [shown], at [depth].
     * The example has [source] there, or nothing.
     */
    private fun follow(
        source: JsonElement?,
        given: JsonElement,
        shown: JsonElement,
        paths: List<List<String>>,
        depth: Int,
        found: MutableMap<List<String>, JsonObject>,
    ) {
        val (here, inside) = paths.partition { it.size == depth }
        if (here.isNotEmpty() && shown is JsonObject && isKept(source, given, shown)) here.associateWithTo(found) { shown }
        if (inside.isEmpty()) return
        val byKey = inside.groupBy { it[depth] }
        if (given is JsonArray && shown is JsonArray) {
            val sources = source as? JsonArray
            val items = inOrder(given, shown) ?: return
            val kept = if (areKept(sources, given, items)) items else reordered(given, shown) ?: items
            byKey.forEach { (key, next) ->
                val at = key.toInt()
                follow(sources?.getOrNull(at), given[at], kept[at], next, depth + 1, found)
            }
        } else if (given is JsonObject && shown is JsonObject) {
            val sources = source as? JsonObject
            byKey.forEach { (key, next) ->
                shown[key]?.let { follow(sources?.get(key), given.getValue(key), it, next, depth + 1, found) }
            }
        }
    }

    /**
     * What each item of [given] became when [shown] has them in the same order, where a set may have merged equal ones.
     * Null when others are missing.
     */
    private fun inOrder(
        given: JsonArray,
        shown: JsonArray,
    ): List<JsonElement>? {
        if (given.size == shown.size) return shown
        val different = given.distinct()
        if (different.size != shown.size || shown.distinct().size != shown.size) return null
        val byItem = different.zip(shown).toMap()
        return given.map(byItem::getValue)
    }

    /**
     * What each item of [given] became when [shown] has them in another order, for a set that has none of its own. Null
     * when they cannot be told by the properties of the first given one.
     */
    private fun reordered(
        given: JsonArray,
        shown: JsonArray,
    ): List<JsonElement>? {
        val names = (given.firstOrNull() as? JsonObject)?.keys.orEmpty()
        val byGiven = shown.associateBy { if (it is JsonObject) JsonObject(it.filterKeys(names::contains)) else it }
        if (byGiven.size != shown.size || given.distinct().size != shown.size) return null
        return given.map { byGiven[it] ?: return null }
    }

    private fun areKept(
        sources: JsonArray?,
        given: JsonArray,
        shown: List<JsonElement>,
    ): Boolean = given.indices.all { isKept(sources?.getOrNull(it), given[it], shown[it]) }

    /**
     * Whether [shown] has all that is [given]. It may have more, which the constructors added, and lack a made-up value,
     * which is not written when it happens to be a default. A value of the [source] in the example was written, so it is
     * none, and an object without it is another one.
     */
    private fun isKept(
        source: JsonElement?,
        given: JsonElement,
        shown: JsonElement,
    ): Boolean =
        when {
            given is JsonObject && shown is JsonObject -> {
                val sources = source as? JsonObject
                given.all { (name, value) ->
                    val before = sources?.get(name)
                    shown[name]?.let { isKept(before, value, it) } ?: !hasAnyOf(before, value)
                }
            }

            given is JsonArray && shown is JsonArray -> {
                val items = inOrder(given, shown)
                items != null && (areKept(source as? JsonArray, given, items) || reordered(given, shown) != null)
            }

            given is JsonPrimitive && shown is JsonPrimitive -> {
                given == shown || isSameNumber(given, shown)
            }

            else -> {
                false
            }
        }

    /** Whether [given] still has a value that the [source] in the example has at the same place. */
    private fun hasAnyOf(
        source: JsonElement?,
        given: JsonElement,
    ): Boolean =
        source == given ||
            when {
                source is JsonObject && given is JsonObject -> given.any { (name, value) -> hasAnyOf(source[name], value) }
                source is JsonArray && given is JsonArray -> source.zip(given).any { (before, value) -> hasAnyOf(before, value) }
                else -> false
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
