package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Compares the JSON of an example with the schema walked for its class, by JSON type only, so that a serializer that
 * writes something else than its descriptor says does not give a silently wrong schema. Anything deeper than
 * [maxDepth] levels of the JSON is not read.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ExampleCheck(
    private val maxDepth: Int,
) {
    private val resolver = ElementResolver(maxDepth)

    /**
     * Fails with an [IllegalArgumentException] when [encoded] has another JSON type than [schema] says somewhere. The
     * message names the path, the serial name and both types, never the value.
     */
    fun check(
        schema: WalkedSchema,
        encoded: JsonElement,
    ) {
        val root = schema.definitions.getValue(schema.root)
        Run(schema).node(root.descriptor, root.model, encoded, 0, SchemaNames.shorten(root.descriptor.serialName))
    }

    private inner class Run(
        private val schema: WalkedSchema,
    ) {
        private val overrideTypes = HashMap<String, String>()

        fun node(
            descriptor: SerialDescriptor,
            model: SchemaModel,
            element: JsonElement,
            depth: Int,
            location: String,
        ) {
            if (depth > maxDepth) return
            when (model) {
                SchemaModel.Unknown -> {}

                is SchemaModel.Ref -> {
                    definition(model.name, element, depth, location)
                }

                is SchemaModel.Variant -> {
                    definition(model.ref, element, depth, location)
                }

                is SchemaModel.Alias -> {
                    property(descriptor, model.use, element, depth, location)
                }

                is SchemaModel.Primitive -> {
                    requireType(model.type, descriptor, element, location)
                }

                is SchemaModel.Enum -> {
                    requireType("string", descriptor, element, location)
                }

                is SchemaModel.Override -> {
                    val type =
                        overrideTypes.getOrPut(model.json) {
                            Json
                                .parseToJsonElement(model.json)
                                .jsonObject
                                .getValue("type")
                                .jsonPrimitive.content
                        }
                    requireType(type, descriptor, element, location, overridden = true)
                }

                is SchemaModel.Array -> {
                    requireType("array", descriptor, element, location)
                    val item = resolver.resolve(descriptor).descriptor.getElementDescriptor(0)
                    (element as JsonArray).forEach { property(item, model.items, it, depth + 1, "$location[]") }
                }

                is SchemaModel.Dictionary -> {
                    requireType("object", descriptor, element, location)
                    val value = resolver.resolve(descriptor).descriptor.getElementDescriptor(1)
                    (element as JsonObject).values.forEach { property(value, model.values, it, depth + 1, "$location{}") }
                }

                is SchemaModel.Object -> {
                    requireType("object", descriptor, element, location)
                    properties(descriptor, model, element as JsonObject, depth, location)
                }

                is SchemaModel.OneOf -> {
                    requireType("object", descriptor, element, location)
                    // A value that is not in the mapping says nothing about which variant this is.
                    val tag = (element as JsonObject)[model.discriminator] as? JsonPrimitive
                    val variant = tag?.let { model.mapping[it.content] } ?: return
                    node(descriptor, schema.definitions.getValue(variant).model, element, depth, location)
                }
            }
        }

        private fun definition(
            name: String,
            element: JsonElement,
            depth: Int,
            location: String,
        ) {
            val definition = schema.definitions.getValue(name)
            node(definition.descriptor, definition.model, element, depth, location)
        }

        private fun property(
            descriptor: SerialDescriptor,
            use: SchemaModel.Property,
            element: JsonElement,
            depth: Int,
            location: String,
        ) {
            if (element is JsonNull && use.nullable) return
            node(descriptor, use.schema, element, depth, location)
        }

        private fun properties(
            descriptor: SerialDescriptor,
            model: SchemaModel.Object,
            element: JsonObject,
            depth: Int,
            location: String,
        ) {
            for (index in 0 until descriptor.elementsCount) {
                val name = descriptor.getElementName(index)
                val value = element[name] ?: continue
                val use = model.properties.getValue(name)
                val path = "$location.${SchemaNames.shorten(name)}"
                property(descriptor.getElementDescriptor(index), use, value, depth + 1, path)
            }
        }
    }

    private fun requireType(
        type: String,
        descriptor: SerialDescriptor,
        element: JsonElement,
        location: String,
        overridden: Boolean = false,
    ) {
        val expected = if (type == "integer") "number" else type
        var found = jsonType(element)
        val fraction = type == "integer" && found == "number" && !isIntegral(element as JsonPrimitive)
        if (fraction) found = "number with a fraction"
        require(found == expected) {
            val plain = descriptor.nonNullOriginal
            // The serial name of a contextual serializer does not say which class it is for.
            val name = plain.capturedKClass?.java?.name ?: plain.serialName
            val prefix = "${SchemaNames.shorten(location)}: ${SchemaNames.shorten(name)}: "
            val mismatch = "JSON ${if (fraction) type else expected}, but the example is written as JSON $found"
            if (overridden) {
                "${prefix}the override's `type` contradicts the example: it says $mismatch"
            } else {
                "${prefix}the schema says $mismatch${plain.overrideHint(location)}"
            }
        }
    }

    // NaN and the infinities are no integers either.
    private fun isIntegral(number: JsonPrimitive): Boolean =
        number.content
            .toBigDecimalOrNull()
            ?.stripTrailingZeros()
            ?.let { it.scale() <= 0 } == true

    private fun jsonType(element: JsonElement): String =
        when {
            element is JsonNull -> "null"
            element is JsonObject -> "object"
            element is JsonArray -> "array"
            (element as JsonPrimitive).isString -> "string"
            element.content == "true" || element.content == "false" -> "boolean"
            else -> "number"
        }
}
