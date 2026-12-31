package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.JsonObject

/**
 * Looks through value classes, whose JSON is that of their single property, and finds the override of an element,
 * which ends the search for what it is written as.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ElementResolver(
    private val maxDepth: Int,
    private val overrides: SchemaOverrides = SchemaOverrides.Builder().build(),
) {
    /**
     * What an element is written as: the [descriptor] below every value class, never nullable itself, whether `null`
     * is allowed at any level, and the innermost value class, if there is one. With an [override], [descriptor] and
     * [inline] are where it was found.
     */
    data class Resolved(
        val descriptor: SerialDescriptor,
        val nullable: Boolean = false,
        val inline: SerialDescriptor? = null,
        val override: JsonObject? = null,
    )

    /**
     * Resolves [element], which [type] is the class of when an example tells it. Fails with an
     * [IllegalArgumentException] for more than [maxDepth] nested value classes.
     */
    fun resolve(
        element: SerialDescriptor,
        type: Class<*>? = null,
    ): Resolved {
        var current = element.nonNullOriginal
        var nullable = element.isNullable
        var inline: SerialDescriptor? = null
        var overridden: Resolved? = null
        var override = type?.let { overrides.types[it] } ?: overrideOf(current)
        var levels = 0
        while (true) {
            if (override != null && overridden == null) overridden = Resolved(current, inline = inline, override = override)
            if (!current.isInline) break
            require(levels++ < maxDepth) {
                "${SchemaNames.shorten(element.serialName)}: more than $maxDepth nested value classes are not supported"
            }
            inline = current
            val wrapped = current.getElementDescriptor(0)
            // The levels below an override still tell whether null can be written.
            nullable = nullable || wrapped.isNullable
            current = wrapped.nonNullOriginal
            override = overrideOf(current)
        }
        return overridden?.copy(nullable = nullable) ?: Resolved(current, nullable, inline)
    }

    /** The type of the items of the list or the values of the map [collection], or null for any other type. */
    fun entryOf(collection: SerialDescriptor): SerialDescriptor? =
        when (collection.kind) {
            StructureKind.LIST -> resolve(collection.getElementDescriptor(0)).descriptor
            StructureKind.MAP -> resolve(collection.getElementDescriptor(1)).descriptor
            else -> null
        }

    /** The override of [descriptor] itself: by the class of a contextual one, otherwise by its serial name. */
    fun overrideOf(descriptor: SerialDescriptor): JsonObject? {
        val plain = descriptor.nonNullOriginal
        return plain.capturedKClass?.let { overrides.types[it.javaObjectType] } ?: overrides.serialNames[plain.serialName]
    }
}
