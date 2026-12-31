package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One thing below an object that can change while the rest stays: a scalar, the presence of a value, the size or the
 * keys of a collection, or the subclass of a polymorphic value. All items of a list and all entries of a map are one
 * place and change together.
 *
 * @property variants the changes to try at the place; one that does not fit returns the value as it is.
 * @property finite whether [variants] reach every other value there is.
 * @property combines whether the first change that works may be made together with those of all other leaves.
 * @property readable whether the place is known to be one thing; one that is not may differ only in a part of it.
 * @property absent whether a property is left out at the place, so that the JSON does not show the value it has.
 */
internal class ExampleLeaf(
    private val path: List<Step>,
    val variants: List<(JsonElement) -> JsonElement>,
    val finite: Boolean = false,
    val combines: Boolean = true,
    private val readable: Boolean = true,
    val absent: Boolean = false,
    private val observed: (JsonElement) -> Any? = { it },
) {
    /** [root] with [variant] applied at the place of this leaf. */
    fun change(
        root: JsonElement,
        variant: (JsonElement) -> JsonElement,
    ): JsonElement = replaced(root, 0, variant)

    /** Whether [first] and [second] are known to differ in all that this leaf stands for; never when not [readable]. */
    fun differs(
        first: JsonElement,
        second: JsonElement,
    ): Boolean = readable && observe(first) != observe(second)

    private fun observe(root: JsonElement): List<Any?> {
        val found = ArrayList<Any?>()
        replaced(root, 0) { value -> value.also { found += observed(it) } }
        return found
    }

    private fun replaced(
        value: JsonElement,
        depth: Int,
        change: (JsonElement) -> JsonElement,
    ): JsonElement {
        if (depth == path.size) return change(value)

        fun next(child: JsonElement): JsonElement = replaced(child, depth + 1, change)

        return when (val step = path[depth]) {
            is Step.Property -> {
                val child = (value as? JsonObject)?.get(step.name) ?: return value
                JsonObject(value + (step.name to next(child)))
            }

            is Step.Subclass -> {
                val discriminator = (value as? JsonObject)?.get(step.discriminator) as? JsonPrimitive
                if (discriminator?.content == step.serialName) next(value) else value
            }

            Step.Each -> {
                when (value) {
                    is JsonArray -> JsonArray(value.map(::next))
                    is JsonObject -> JsonObject(value.mapValues { next(it.value) })
                    else -> value
                }
            }
        }
    }

    /** One step of the way from an object to a leaf. */
    sealed interface Step {
        /** Into the property called [name]. */
        data class Property(
            val name: String,
        ) : Step

        /** Stays at a polymorphic value, but only when its [discriminator] is [serialName]. */
        data class Subclass(
            val discriminator: String,
            val serialName: String,
        ) : Step

        /** Into every item of a list or every value of a map. */
        data object Each : Step
    }
}
