package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray

/**
 * The JSON [output] of the objects of one class that were decoded together from [input].
 *
 * @property isComplete whether each object of [input] came out as itself, which [output] then has at the same index.
 * Otherwise [output] has the objects that are left, of which it is not known what they were.
 */
internal class DecodedObjects(
    val input: JsonArray,
    val output: JsonArray,
    val isComplete: Boolean = true,
)
