package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray

/**
 * The JSON [output] of the objects of one class that were decoded together from [input].
 *
 * @property isComplete whether each object of [input] came out as itself, which [output] then has at the same index.
 * Otherwise [output] has the objects that are left, of which it is not known what they were.
 * @param parts the decodings that this one was put together from, when it is not one that was made as it is.
 */
internal class DecodedObjects(
    val input: JsonArray,
    val output: JsonArray,
    val isComplete: Boolean = true,
    parts: List<DecodedObjects>? = null,
) {
    /**
     * Every decoding that the serializer accepted to tell this one, complete or not: only this one, unless its objects
     * were also decoded without each other. A default was computed in each of them, whatever became of the whole.
     */
    val accepted: List<DecodedObjects> = parts ?: listOf(this)
}
