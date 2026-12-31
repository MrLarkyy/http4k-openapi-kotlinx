package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nonNullOriginal

private const val UNIT_SERIAL_NAME = "kotlin.Unit"

/**
 * Whether this element of another descriptor may stand for a value of any type. Inside a generic class, the
 * serialization compiler plugin of some Kotlin versions (2.4.21, but not 2.5.0) describes a type argument of a sealed
 * type as `kotlin.Unit`, although the JSON holds the real value. A property that really is a `Unit` looks the same.
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun SerialDescriptor.isUnknownType(): Boolean = nonNullOriginal.serialName == UNIT_SERIAL_NAME
