package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nonNullOriginal

/** Looks through value classes, whose JSON is that of their single property. */
@OptIn(ExperimentalSerializationApi::class)
internal class ElementResolver(
    private val maxDepth: Int,
) {
    /**
     * What an element is written as: the [descriptor] below every value class, never nullable itself, whether `null`
     * is allowed at any level, and the innermost value class, if there is one.
     */
    data class Resolved(
        val descriptor: SerialDescriptor,
        val nullable: Boolean = false,
        val inline: SerialDescriptor? = null,
    )

    /** Resolves [element]. Fails with an [IllegalArgumentException] for more than [maxDepth] nested value classes. */
    fun resolve(element: SerialDescriptor): Resolved {
        var current = element.nonNullOriginal
        var nullable = element.isNullable
        var inline: SerialDescriptor? = null
        var levels = 0
        while (current.isInline) {
            require(levels++ < maxDepth) {
                "${SchemaNames.shorten(element.serialName)}: more than $maxDepth nested value classes are not supported"
            }
            inline = current
            val wrapped = current.getElementDescriptor(0)
            nullable = nullable || wrapped.isNullable
            current = wrapped.nonNullOriginal
        }
        return Resolved(current, nullable, inline)
    }
}
