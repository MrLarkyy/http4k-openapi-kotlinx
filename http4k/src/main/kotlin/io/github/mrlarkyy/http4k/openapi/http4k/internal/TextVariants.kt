package io.github.mrlarkyy.http4k.openapi.http4k.internal

/** Changes of a string: coarse ones that touch every part of it, and small ones that a checked text may accept. */
internal object TextVariants {
    private const val MAX_GROUPS = 8

    /**
     * A longer text, one with every letter and digit replaced, the empty one, and the last character of each of the
     * first [MAX_GROUPS] groups of letters or digits one up and one down, which moves dates and identifiers.
     */
    val ALL: List<(String) -> String> =
        listOf<(String) -> String>({ it + "x" }, ::rotated, { "" }) +
            (0 until MAX_GROUPS).flatMap { group ->
                listOf<(String) -> String>({ nudged(it, group, 1) }, { nudged(it, group, -1) })
            }

    /** [text] with every letter and digit replaced by another one, so its length and shape stay. */
    fun rotated(text: String): String = String(CharArray(text.length) { rotate(text[it]) })

    // Nine becomes one, so that a number gets no leading zero.
    private fun rotate(char: Char): Char =
        when {
            char == 'z' -> 'a'
            char == 'Z' -> 'A'
            char == '9' -> '1'
            !char.isLetterOrDigit() -> char
            sameGroup(char, char + 1) -> char + 1
            else -> char - 1
        }

    private fun nudged(
        text: String,
        group: Int,
        by: Int,
    ): String {
        var ends = 0
        for (index in text.indices) {
            val char = text[index]
            val isEnd = char.isLetterOrDigit() && (index == text.lastIndex || !sameGroup(char, text[index + 1]))
            if (!isEnd || ends++ < group) continue
            val other = char + by
            return if (sameGroup(char, other)) text.replaceRange(index, index + 1, other.toString()) else text
        }
        return text
    }

    private fun sameGroup(
        first: Char,
        second: Char,
    ): Boolean = (first.isLetter() && second.isLetter()) || (first.isDigit() && second.isDigit())
}
