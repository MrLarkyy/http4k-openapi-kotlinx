package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Checks a user's schema override against the keywords that mean the same in OpenAPI 3.0 and 3.1. A failure names the
 * override, the keyword and its JSON pointer, never a value.
 */
internal object OverrideSchemaValidator {
    private const val MAX_LENGTH = 4096
    private const val MAX_DEPTH = 16

    private val TYPES = setOf("string", "number", "integer", "boolean", "array", "object")
    private val TEXTS = setOf("format", "title", "description", "pattern")
    private val COUNTS = setOf("minLength", "maxLength", "minItems", "maxItems", "minProperties", "maxProperties")
    private val BOUNDS = setOf("minimum", "maximum")
    private val FLAGS = setOf("uniqueItems", "deprecated", "readOnly", "writeOnly")

    private val NUMBER = Regex("""-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?""")
    private val INTEGER = Regex("""-?(0|[1-9]\d*)""")

    /** A deep copy of [schema], which later changes to the maps and lists behind the original do not reach. */
    fun validated(
        key: String,
        schema: JsonObject,
    ): JsonObject {
        val copy = Copy(key).of(schema, "", 1) as JsonObject
        check(key, copy, "")
        return copy
    }

    // Measures while it copies, so that a huge or endlessly nested input is given up on early.
    private class Copy(
        private val key: String,
    ) {
        private var length = 0

        fun of(
            element: JsonElement,
            pointer: String,
            depth: Int,
        ): JsonElement =
            when (element) {
                is JsonObject -> {
                    enter(pointer, depth, element.size)
                    JsonObject(
                        element.entries.associate { (name, value) ->
                            val child = "$pointer/${escaped(name)}"
                            count(name.length, child)
                            count(JsonPrimitive(name).toString().length - name.length + 1, child)
                            name to of(value, child, depth + 1)
                        },
                    )
                }

                is JsonArray -> {
                    enter(pointer, depth, element.size)
                    JsonArray(element.mapIndexed { index, value -> of(value, "$pointer/$index", depth + 1) })
                }

                is JsonPrimitive -> {
                    // The length is counted before the text is escaped, which would copy a huge string.
                    count(element.content.length, pointer)
                    val written = element.toString()
                    count(written.length - element.content.length, pointer)
                    if (!element.isString && element !is JsonNull && !isLiteral(element.content)) {
                        fail(key, pointer, "not a JSON value")
                    }
                    element
                }
            }

        private fun enter(
            pointer: String,
            depth: Int,
            size: Int,
        ) {
            if (depth > MAX_DEPTH) fail(key, pointer, "nested deeper than $MAX_DEPTH levels")
            // Two brackets and the commas.
            count(if (size == 0) 2 else size + 1, pointer)
        }

        private fun count(
            characters: Int,
            pointer: String,
        ) {
            length += characters
            if (length > MAX_LENGTH) fail(key, pointer, "longer than $MAX_LENGTH characters of JSON")
        }

        private fun isLiteral(content: String): Boolean = content == "true" || content == "false" || NUMBER.matches(content)
    }

    private fun check(
        key: String,
        schema: JsonObject,
        pointer: String,
    ) {
        if (schema.isEmpty()) return
        val type =
            (schema["type"] as? JsonPrimitive)?.takeIf { it.isString && it.content in TYPES }?.content
                ?: fail(key, "$pointer/type", "a schema other than {} needs one of the types ${TYPES.joinToString()}")
        if (type == "array" && "items" !in schema) fail(key, "$pointer/items", "an array needs 'items'")
        schema.forEach { (keyword, value) -> checkKeyword(key, keyword, value, type, "$pointer/${escaped(keyword)}") }
    }

    private fun checkKeyword(
        key: String,
        keyword: String,
        value: JsonElement,
        type: String,
        pointer: String,
    ) {
        fun expect(
            valid: Boolean,
            expected: String,
        ) {
            if (!valid) fail(key, pointer, "keyword '$keyword' must be $expected")
        }

        when (keyword) {
            // 'type' is checked by the caller, and an example may be any JSON.
            "type", "example" -> {}

            in TEXTS -> {
                expect(isText(value), "a string")
            }

            in COUNTS -> {
                expect(isCount(value), "a non-negative integer")
            }

            in BOUNDS -> {
                expect(isNumber(value), "a number")
            }

            "multipleOf" -> {
                expect(isPositive(value), "a number above zero")
            }

            in FLAGS -> {
                expect(isBoolean(value), "a boolean")
            }

            "default" -> {
                expect(matches(value, type), "of type $type")
            }

            "enum" -> {
                val values = value as? JsonArray
                expect(
                    values != null && values.isNotEmpty() && values.all { matches(it, type) } && isDistinct(values),
                    "a non-empty array of distinct values of type $type",
                )
            }

            "required" -> {
                val names = value as? JsonArray
                expect(
                    names != null && names.isNotEmpty() && names.all(::isText) && isDistinct(names),
                    "a non-empty array of distinct strings",
                )
            }

            "items" -> {
                check(key, value as? JsonObject ?: fail(key, pointer, "keyword 'items' must be a schema"), pointer)
            }

            "properties" -> {
                val properties = value as? JsonObject ?: fail(key, pointer, "keyword 'properties' must be an object")
                properties.forEach { (name, property) ->
                    val child = "$pointer/${escaped(name)}"
                    check(key, property as? JsonObject ?: fail(key, child, "a property must be a schema"), child)
                }
            }

            "additionalProperties" -> {
                if (value is JsonObject) {
                    check(key, value, pointer)
                } else {
                    expect(isBoolean(value), "a boolean or a schema")
                }
            }

            "nullable" -> {
                fail(key, pointer, "keyword 'nullable' is not allowed, nullability comes from the property")
            }

            else -> {
                fail(key, pointer, "keyword '$keyword' is not supported")
            }
        }
    }

    private fun isText(value: JsonElement): Boolean = value is JsonPrimitive && value.isString

    private fun isBoolean(value: JsonElement): Boolean =
        value is JsonPrimitive && !value.isString && (value.content == "true" || value.content == "false")

    private fun isNumber(value: JsonElement): Boolean = value is JsonPrimitive && !value.isString && NUMBER.matches(value.content)

    private fun isInteger(value: JsonElement): Boolean = value is JsonPrimitive && !value.isString && INTEGER.matches(value.content)

    private fun isCount(value: JsonElement): Boolean = isInteger(value) && !(value as JsonPrimitive).content.startsWith('-')

    private fun isPositive(value: JsonElement): Boolean =
        isNumber(value) && (value as JsonPrimitive).content.toBigDecimalOrNull()?.let { it.signum() > 0 } == true

    private fun matches(
        value: JsonElement,
        type: String,
    ): Boolean =
        when (type) {
            "string" -> isText(value)
            "number" -> isNumber(value)
            "integer" -> isInteger(value)
            "boolean" -> isBoolean(value)
            "array" -> value is JsonArray
            else -> value is JsonObject
        }

    // Numbers are equal by value in JSON Schema: 1 and 1.0 are the same entry.
    private fun isDistinct(values: JsonArray): Boolean =
        values
            .map { if (isNumber(it)) (it as JsonPrimitive).content.toBigDecimalOrNull()?.stripTrailingZeros() else it }
            .toSet()
            .size == values.size

    private fun escaped(name: String): String = name.replace("~", "~0").replace("/", "~1")

    private fun fail(
        key: String,
        pointer: String,
        reason: String,
    ): Nothing = throw IllegalArgumentException("Schema override for $key is invalid at '$pointer': $reason")
}
