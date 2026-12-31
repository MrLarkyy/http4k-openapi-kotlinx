package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Keeps the defaults that the user left out out of the document: that of an [omitted] property of the class with that
 * serial name, and every default that holds an object of such a class, which would show the omitted value.
 */
internal class OmittedDefaults(
    private val omitted: Map<String, Set<String>>,
    private val polymorphic: PolymorphicDescriptors,
) {
    /** The [defaults] of the definition called [name] in [schema] that may be written. */
    fun without(
        schema: WalkedSchema,
        name: String,
        defaults: Map<String, JsonElement>,
    ): Map<String, JsonElement> {
        if (omitted.isEmpty() || defaults.isEmpty()) return defaults
        val definition = schema.definitions.getValue(name)
        val properties = (definition.model as SchemaModel.Object).properties
        val own = omitted[definition.descriptor.serialName].orEmpty()
        return defaults.filter { (property, value) ->
            property !in own && !holds(schema, properties.getValue(property).schema, value)
        }
    }

    // Overridden and unknown types are not read, so nothing in their values is known to be of a class.
    private fun holds(
        schema: WalkedSchema,
        model: SchemaModel,
        value: JsonElement,
    ): Boolean =
        when {
            model is SchemaModel.Ref && value is JsonObject -> definitionHolds(schema, model.name, value)
            model is SchemaModel.Array && value is JsonArray -> value.any { holds(schema, model.items.schema, it) }
            model is SchemaModel.Dictionary && value is JsonObject -> value.values.any { holds(schema, model.values.schema, it) }
            else -> false
        }

    private fun definitionHolds(
        schema: WalkedSchema,
        name: String,
        value: JsonObject,
    ): Boolean {
        val definition = schema.definitions.getValue(name)
        return when (val model = definition.model) {
            is SchemaModel.Object -> {
                definition.descriptor.serialName in omitted ||
                    model.properties.any { (property, use) -> value[property]?.let { holds(schema, use.schema, it) } == true }
            }

            is SchemaModel.OneOf -> {
                val subclass = polymorphic.subclassOf(definition.descriptor, value)?.serialName
                val variant = model.mapping[subclass]?.let { schema.definitions.getValue(it).model } as? SchemaModel.Variant
                // A value whose class cannot be told may be of any, so it is not written.
                variant == null || definitionHolds(schema, variant.ref, value)
            }

            is SchemaModel.Alias -> {
                holds(schema, model.use.schema, value)
            }

            else -> {
                false
            }
        }
    }
}
