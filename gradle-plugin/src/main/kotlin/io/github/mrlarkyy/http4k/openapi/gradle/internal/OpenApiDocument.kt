package io.github.mrlarkyy.http4k.openapi.gradle.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** An OpenAPI 3.0, 3.1 or 3.2 document in JSON (3.2 is what newer http4k writes by default), read with limits because a baseline file is untrusted input. */
internal class OpenApiDocument(
    val root: JsonObject,
) {
    /** Pretty printed in document order with LF line ends, so that a difference of two documents is readable. */
    fun pretty(): String = PRETTY.encodeToString(JsonElement.serializer(), root) + "\n"

    internal companion object {
        private const val MAX_BYTES = 32 * 1024 * 1024
        private const val MAX_DEPTH = 200
        private const val MAX_QUOTED = 20
        private const val MAX_REASON = 1000
        private val VERSION = Regex("""3\.[012]\.\d+(-.+)?""")
        private val NUMBER = Regex("""-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?""")

        @OptIn(ExperimentalSerializationApi::class)
        private val PRETTY =
            Json {
                prettyPrint = true
                prettyPrintIndent = "  "
            }

        fun read(file: File): OpenApiDocument {
            val text = text(file)
            if (tooDeep(text)) fail(file, "it is nested more than $MAX_DEPTH levels deep")
            val root =
                try {
                    Json.parseToJsonElement(text)
                } catch (invalid: SerializationException) {
                    // The following lines of the message quote the document.
                    fail(file, "it is not valid JSON: ${invalid.message?.substringBefore('\n')}")
                }
            if (root !is JsonObject) fail(file, "it is not a JSON object")
            if (!literalsValid(root)) fail(file, "it is not valid JSON: it has a value that is no literal or number")
            val version = (root["openapi"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (version == null || !VERSION.matches(version)) {
                fail(file, "its 'openapi' field is not a 3.0.x, 3.1.x or 3.2.x version but ${version?.take(MAX_QUOTED)}")
            }
            return OpenApiDocument(root)
        }

        private fun text(file: File): String {
            if (!file.isFile) fail(file, "the file does not exist")
            val bytes = file.inputStream().use { it.readNBytes(MAX_BYTES + 1) }
            if (bytes.size > MAX_BYTES) fail(file, "it is larger than $MAX_BYTES bytes")
            return try {
                Charsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
                    .removePrefix("\uFEFF")
            } catch (invalid: CharacterCodingException) {
                throw DocumentException(message(file, "it is not UTF-8"), invalid)
            }
        }

        /** Checked before parsing, so that no input can exhaust the stack. */
        private fun tooDeep(text: String): Boolean {
            var depth = 0
            var inString = false
            var escaped = false
            for (character in text) {
                when {
                    escaped -> escaped = false
                    inString && character == '\\' -> escaped = true
                    character == '"' -> inString = !inString
                    inString -> Unit
                    character == '{' || character == '[' -> if (++depth > MAX_DEPTH) return true
                    character == '}' || character == ']' -> depth--
                }
            }
            return false
        }

        /** The JSON parser accepts any unquoted word as a value. */
        private fun literalsValid(element: JsonElement): Boolean =
            when (element) {
                is JsonObject -> element.values.all(::literalsValid)
                is JsonArray -> element.all(::literalsValid)
                JsonNull -> true
                is JsonPrimitive -> element.isString || literal(element.content)
            }

        private fun literal(content: String): Boolean =
            content == "true" ||
                content == "false" ||
                (NUMBER.matches(content) && content.toDouble().isFinite())

        private fun fail(
            file: File,
            reason: String,
        ): Nothing = throw DocumentException(message(file, reason))

        /** A reason can quote the document, and it ends up in the log: no control characters, and no endless line. */
        private fun message(
            file: File,
            reason: String,
        ): String = "Cannot read the OpenAPI document $file: ${reason.take(MAX_REASON).filterNot { it.isISOControl() }}"
    }
}
