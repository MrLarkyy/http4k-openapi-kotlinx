package io.github.mrlarkyy.http4k.extras.conditional

import org.http4k.core.etag.ETag
import org.http4k.core.etag.FieldValue

/**
 * Entity tags of RFC 9110 section 8.8.3. http4k's own request parser is not used: it drops malformed tags, so a broken
 * precondition would pass for another one, and it rejects the empty tag.
 */
internal object EntityTags {
    private const val WEAK_PREFIX = "W/"

    /** Whether [value] can be the opaque part of an entity tag, without the quotes around it. */
    fun isValidValue(value: String): Boolean = value.all(::isTagCharacter)

    /** The single entity tag that [text] consists of, or null. */
    fun parseTag(text: String): ETag? {
        val trimmed = text.trim(::isWhitespace)
        val end = endOfTag(trimmed, 0)
        return if (end == trimmed.length) tag(trimmed, 0, end) else null
    }

    /** `*` or the list of entity tags in [text], or null when it is neither. */
    fun parseList(text: String): FieldValue? {
        if (text.trim(::isWhitespace) == "*") return FieldValue.Wildcard
        val tags = mutableListOf<ETag>()
        var index = skip(text, 0, separators = true)
        while (index < text.length) {
            val end = endOfTag(text, index)
            if (end < 0) return null
            tags += tag(text, index, end)
            index = skip(text, end, separators = false)
            if (index < text.length && text[index] != ',') return null
            index = skip(text, index, separators = true)
        }
        return FieldValue.ETags(tags)
    }

    /** Strong comparison of [field] with the tag of the current representation, null when there is none. */
    fun matchesStrongly(
        field: FieldValue,
        current: ETag?,
    ): Boolean =
        current != null &&
            when (field) {
                is FieldValue.Wildcard -> true
                is FieldValue.ETags -> !current.weak && field.value.any { !it.weak && it.value == current.value }
            }

    /** Weak comparison of [field] with the tag of the current representation, null when there is none. */
    fun matchesWeakly(
        field: FieldValue,
        current: ETag?,
    ): Boolean =
        current != null &&
            when (field) {
                is FieldValue.Wildcard -> true
                is FieldValue.ETags -> field.value.any { it.value == current.value }
            }

    /** The index after the tag that starts at [start], or -1 when none starts there. */
    private fun endOfTag(
        text: String,
        start: Int,
    ): Int {
        var index = if (text.startsWith(WEAK_PREFIX, start)) start + WEAK_PREFIX.length else start
        if (index >= text.length || text[index] != '"') return -1
        index++
        while (index < text.length && isTagCharacter(text[index])) index++
        return if (index < text.length && text[index] == '"') index + 1 else -1
    }

    private fun tag(
        text: String,
        start: Int,
        end: Int,
    ): ETag {
        val weak = text.startsWith(WEAK_PREFIX, start)
        val opening = if (weak) start + WEAK_PREFIX.length else start
        return ETag(text.substring(opening + 1, end - 1), weak)
    }

    private fun skip(
        text: String,
        start: Int,
        separators: Boolean,
    ): Int {
        var index = start
        while (index < text.length && (isWhitespace(text[index]) || (separators && text[index] == ','))) index++
        return index
    }

    private fun isWhitespace(character: Char): Boolean = character == ' ' || character == '\t'

    private fun isTagCharacter(character: Char): Boolean = character == '!' || character in '#'..'~' || character in '\u0080'..'\u00ff'
}
