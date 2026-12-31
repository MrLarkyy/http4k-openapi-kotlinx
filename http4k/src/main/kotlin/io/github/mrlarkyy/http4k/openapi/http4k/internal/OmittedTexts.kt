package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The texts in the [values] that constructors gave to omitted properties. Another default may show one of them without
 * reading the property, for instance through a shared constant. Numbers and the empty text are too common to tell.
 */
internal class OmittedTexts(
    values: List<JsonElement>,
) {
    private val texts = values.flatMapTo(HashSet(), ::textsOf).apply { remove("") }
    private val long = texts.filter { it.length >= MIN_PART_LENGTH }

    /** Whether [default] holds one of the texts, or a text with one of at least [MIN_PART_LENGTH] characters in it. */
    fun areIn(default: JsonElement): Boolean = texts.isNotEmpty() && textsOf(default).any { it in texts || long.any(it::contains) }

    private fun textsOf(element: JsonElement): List<String> =
        when (element) {
            is JsonArray -> element.flatMap(::textsOf)
            is JsonObject -> element.flatMap { (key, value) -> textsOf(value) + key }
            is JsonPrimitive -> if (element.isString) listOf(element.content) else emptyList()
        }

    private companion object {
        /** Shorter texts, such as a country code, are part of many others by chance. */
        const val MIN_PART_LENGTH = 4
    }
}
