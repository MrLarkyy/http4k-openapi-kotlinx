package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonObject

/** The JSON [output] of an object that was decoded from [input]. */
internal class DecodedObject(
    val input: JsonObject,
    val output: JsonObject,
)
