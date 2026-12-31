package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray

/** The JSON [output] of the objects of one class that were decoded together from [input]; a set may have merged some. */
internal class DecodedObjects(
    val input: JsonArray,
    val output: JsonArray,
) {
    /** What each object of [input] became, or null when a set merged some and it is not known which one is which. */
    val aligned: JsonArray?
        get() =
            when {
                output.size == input.size -> output

                // A set merges only equal objects, so all of them became the one that is left.
                output.distinct().size == 1 -> JsonArray(input.map { output.first() })

                else -> null
            }
}
