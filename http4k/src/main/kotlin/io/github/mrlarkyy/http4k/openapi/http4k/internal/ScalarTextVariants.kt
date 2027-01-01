package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Changes and reading of one JSON scalar whose meaning the descriptor does not tell. A text, and a number by its
 * content, shows one [Part] for each letter or digit, so that a default that copies a piece of it is noticed unless
 * every piece was seen to change. The number of changes does not grow with the length.
 */
internal object ScalarTextVariants {
    private const val MAX_LENGTH = 64
    private const val MAX_GROUPS = 8

    private val ISO =
        Regex("""(\d{4}-\d{2}-\d{2})?(T)?(\d{2}:\d{2}(?::\d{2})?)?(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})?""")

    /** One letter or digit of a text of some length. */
    data class Part(
        val length: Int,
        val index: Int,
        val char: Char,
    )

    /** Seen for a value without parts to follow, which therefore never counts as gone. */
    val UNREADABLE = Any()

    // Two samples of each ISO field that differ from each other in every digit, so any digit differs from one of them.
    private val SAMPLES = listOf(Triple("1987-12-30", "13:27:41", "+05:30"), Triple("2046-01-19", "02:58:09", "-11:45"))

    private val TEXT_CHANGES: List<(String) -> String> = textChanges()

    /** The changes to try for [values], or null when they are not scalars of one kind whose parts can be followed. */
    fun changesOf(values: List<JsonElement>): List<(JsonElement) -> JsonElement>? {
        val scalars = values.filterIsInstance<JsonPrimitive>().filter { it !is JsonNull }
        if (scalars.size != values.size || scalars.mapTo(HashSet(), ::kindOf).size != 1) return null
        val kind = kindOf(scalars.first())
        if (kind == Kind.BOOLEAN) return listOf(changing { JsonPrimitive(it.booleanOrNull != true) })
        if (scalars.any { !isFollowed(it.content) }) return null
        return TEXT_CHANGES.map { change ->
            changing { value ->
                val changed = change(value.content)
                if (kind == Kind.TEXT) JsonPrimitive(changed) else number(changed) ?: value
            }
        }
    }

    /** What [value] shows: a boolean itself, the parts of a text or number, otherwise [UNREADABLE]. */
    fun observed(value: JsonElement): Collection<Any?> {
        if (value !is JsonPrimitive || value is JsonNull) return listOf(UNREADABLE)
        if (kindOf(value) == Kind.BOOLEAN) return listOf(value)
        val text = value.content
        if (!isFollowed(text)) return listOf(UNREADABLE)
        val isIso = isoFields(text) != null
        return text.indices
            .filter { text[it].isLetterOrDigit() && !(isIso && (text[it] == 'T' || text[it] == 'Z')) }
            .map { Part(text.length, it, text[it]) }
    }

    private enum class Kind { TEXT, NUMBER, BOOLEAN }

    private fun kindOf(value: JsonPrimitive): Kind =
        when {
            value.isString -> Kind.TEXT
            value.booleanOrNull != null -> Kind.BOOLEAN
            else -> Kind.NUMBER
        }

    private fun isFollowed(text: String): Boolean = text.length <= MAX_LENGTH && text.any(Char::isLetterOrDigit)

    private fun changing(change: (JsonPrimitive) -> JsonElement): (JsonElement) -> JsonElement =
        { value -> if (value is JsonPrimitive && value !is JsonNull) change(value) else value }

    private fun number(text: String): JsonPrimitive? {
        val number: Number? = text.toLongOrNull() ?: text.toDoubleOrNull()?.takeIf { it.isFinite() }
        return number?.let(::JsonPrimitive)
    }

    private fun textChanges(): List<(String) -> String> {
        // The first groups and the last one, whose length a default may be computed from.
        val lengths =
            (0..MAX_GROUPS).flatMap { group ->
                listOf<(String) -> String>(
                    { text -> atEndOfGroup(text, group) { "$it$it" } },
                    { text -> atEndOfGroup(text, group) { "" } },
                )
            }
        val numbers =
            listOf<(String) -> String>(
                { text -> if (number(text) == null) text else negated(text) },
                { text -> if (number(text) == null) text else "0" },
                { text -> if (number(text) == null) text else "1" },
            )
        val dates = SAMPLES.map { sample -> { text: String -> sampled(text, sample) } }
        return TextVariants.ALL + TextVariants::rotatedHex + lengths + numbers + dates
    }

    private fun negated(text: String): String = if (text.startsWith('-')) text.drop(1) else "-$text"

    /** [text] with the last character of the group [group] replaced; the group [MAX_GROUPS] is the last one. */
    private fun atEndOfGroup(
        text: String,
        group: Int,
        replacement: (Char) -> String,
    ): String {
        val ends = TextVariants.groupEnds(text)
        val index = (if (group == MAX_GROUPS) ends.lastOrNull() else ends.getOrNull(group)) ?: return text
        return text.replaceRange(index, index + 1, replacement(text[index]))
    }

    private fun isoFields(text: String): MatchResult? = ISO.matchEntire(text)?.takeIf { it.groups[1] != null || it.groups[3] != null }

    /** An ISO [text] with its date, time and offset taken from [sample] and other fraction digits, else [text]. */
    private fun sampled(
        text: String,
        sample: Triple<String, String, String>,
    ): String {
        val fields = isoFields(text)?.groupValues ?: return text
        val (date, separator, time, fraction, offset) = fields.drop(1)
        return buildString {
            if (date.isNotEmpty()) append(sample.first)
            append(separator)
            append(sample.second.take(time.length))
            append(TextVariants.rotated(fraction))
            append(if (offset.length > 1) sample.third else offset)
        }
    }
}
