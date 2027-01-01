package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Changes and reading of one JSON scalar whose meaning the descriptor does not tell. A text, and a number by its
 * content, shows one [Part] for each character but the plain separators, so that a default that copies a piece of it
 * is noticed unless every piece was seen to change. The number of changes does not grow with the length.
 */
internal object ScalarTextVariants {
    private const val MAX_LENGTH = 64
    private const val MAX_GROUPS = 8
    private const val PLAIN_SEPARATORS = " -.:_/,"

    private val ISO =
        Regex("""(\d{4}-\d{2}-\d{2})?(T)?(\d{2}:\d{2}(?::\d{2})?)?(\.\d{1,9})?(Z|[+-]\d{2}:\d{2})?""")

    /** The first number of a text, with its own minus but not with a hyphen that joins it to a word. */
    private val FIRST_NUMBER = Regex("""(?:(?<=^|\s)-)?\d+(?:[.,]\d+)*""")

    /**
     * One character of a text of some length. Its case is folded, so that a change of the case alone does not count as
     * the character being gone.
     *
     * @property holder the number of the object that has the text, as another one may accept what this one rejects.
     */
    data class Part(
        val length: Int,
        val index: Int,
        val char: Char,
        val holder: Int = 0,
    ) {
        /** The same for the characters that two texts of one length have at one index in the same object. */
        val place: Any get() = Triple(holder, length, index)
    }

    /** Seen for a value without parts to follow, which therefore never counts as gone. */
    val UNREADABLE = Any()

    // Two samples of each ISO field that differ from each other in every digit, so any digit differs from one of them.
    private val SAMPLES = listOf(Triple("1987-12-30", "13:27:41", "+05:30"), Triple("2046-01-19", "02:58:09", "-11:45"))

    // What a whole date or time is compared with most: midnight, the epoch and UTC.
    private val ISO_ZERO = Triple("1970-01-01", "00:00:00", "+00:00")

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
        val iso = isoFields(text)
        // A numeric offset is the last six characters; its sign tells something, unlike the other separators.
        val sign = if (iso != null && iso.groupValues[5].length > 1) text.length - 6 else -1
        return text.indices
            .filter { it == sign || isPart(text[it], iso != null) }
            .map { Part(text.length, it, text[it].lowercaseChar()) }
    }

    private fun isPart(
        char: Char,
        isIso: Boolean,
    ): Boolean = char !in PLAIN_SEPARATORS && !(isIso && (char == 'T' || char == 'Z'))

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
                ::zeroed,
                { text -> if (number(text) == null) text else "1" },
            )
        val dates = SAMPLES.map { sample -> { text: String -> sampled(text, sample, TextVariants::rotated) } }
        val signs = listOf<(String) -> String>({ negated(it, 0) }, ::numberNegated, ::caseFlipped, ::offsetInPlaceOfZ)
        return TextVariants.ALL + TextVariants::rotatedHex + lengths + signs + numbers + dates
    }

    /** [text] with its number, or its first one beside other text, as zero; an ISO one at the start of its fields. */
    private fun zeroed(text: String): String =
        when {
            number(text) != null -> "0"
            isoFields(text) != null -> sampled(text, ISO_ZERO) { "" }
            else -> FIRST_NUMBER.replaceFirst(text, "0")
        }

    /** [text] with its sign changed where the first digit is, as in `EUR -5`. */
    private fun numberNegated(text: String): String {
        val digit = text.indexOfFirst(Char::isDigit)
        return if (digit > 0 && text[digit - 1] == '-') negated(text, digit - 1) else negated(text, digit.coerceAtLeast(0))
    }

    /** [text] without the minus at [index], or with one before it. */
    private fun negated(
        text: String,
        index: Int,
    ): String = text.substring(0, index) + if (text.startsWith("-", index)) text.substring(index + 1) else "-" + text.substring(index)

    private fun caseFlipped(text: String): String =
        String(CharArray(text.length) { text[it].run { if (isUpperCase()) lowercaseChar() else uppercaseChar() } })

    /** An ISO [text] in UTC with a numeric offset instead of the `Z`, else [text]. */
    private fun offsetInPlaceOfZ(text: String): String =
        if (isoFields(text)?.groupValues?.get(5) == "Z") text.dropLast(1) + SAMPLES.first().third else text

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

    /** An ISO [text] with its date, time and offset taken from [sample] and its fraction changed by [fractionOf], else [text]. */
    private fun sampled(
        text: String,
        sample: Triple<String, String, String>,
        fractionOf: (String) -> String,
    ): String {
        val fields = isoFields(text)?.groupValues ?: return text
        val (date, separator, time, fraction, offset) = fields.drop(1)
        return buildString {
            if (date.isNotEmpty()) append(sample.first)
            append(separator)
            append(sample.second.take(time.length))
            append(fractionOf(fraction))
            append(if (offset.length > 1) sample.third else offset)
        }
    }
}
