package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.nonNullOriginal

private const val UNIT_SERIAL_NAME = "kotlin.Unit"

/**
 * Whether this element of another descriptor may stand for a value of any type. Inside a generic class, the
 * serialization compiler plugin of some Kotlin versions (2.4.21, but not 2.5.0) describes a type argument of a sealed
 * type as `kotlin.Unit`, although the JSON holds the real value. A property that really is a `Unit` looks the same.
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun SerialDescriptor.isUnknownType(): Boolean = nonNullOriginal.serialName == UNIT_SERIAL_NAME

/** What a failure about this element, found at [location], says about describing it with an override. */
@OptIn(ExperimentalSerializationApi::class)
internal fun SerialDescriptor.overrideHint(location: String = ""): String {
    // A message that had to cut its path has no room for the whole call.
    if (SchemaNames.shorten(location) != location) return "; see SchemaOverrides"
    val plain = nonNullOriginal
    val call =
        if (plain.capturedKClass != null) "type(...)" else "serialName(\"${SchemaNames.shorten(plain.serialName)}\", ...)"
    return "; describe it with SchemaOverrides.Builder().$call"
}
