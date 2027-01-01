package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The texts of `info`: its title, summary, description, terms of service and version, where they are strings. A change
 * of one means nothing to a client even beside a reference that is not followed and can lead anywhere: a string is no
 * object that a reference could be read as. Anything else in `info` can be the target of such a reference.
 */
internal object InfoTexts {
    private const val INFO = "info"
    private val NAMES = setOf("title", "summary", "description", "termsOfService", "version")

    /** [document] without them. */
    fun without(document: JsonObject): JsonObject {
        val info = document[INFO] as? JsonObject ?: return document
        return JsonObject(document + (INFO to JsonObject(info.filterNot { (name, value) -> name in NAMES && isText(value) })))
    }

    /** Whether what differs at [names] is one of them in both documents, where one may lack it. */
    fun differ(
        names: List<String>,
        baseline: JsonObject,
        current: JsonObject,
    ): Boolean {
        if (names.size != 2 || names[0] != INFO || names[1] !in NAMES) return false
        return listOf(baseline, current).all { document ->
            (document[INFO] as? JsonObject)?.get(names[1])?.let(::isText) ?: true
        }
    }

    private fun isText(value: JsonElement): Boolean = value is JsonPrimitive && value.isString
}
