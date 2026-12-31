package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray

/** The JSON [output] of the objects of one class that were decoded together from [input]; a set may have merged some. */
internal class DecodedObjects(
    val input: JsonArray,
    val output: JsonArray,
)
