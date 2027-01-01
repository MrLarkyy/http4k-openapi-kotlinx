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

    /** [rotated], except that the letters a to f stay hexadecimal digits, which identifiers are checked for. */
    fun rotatedHex(text: String): String =
        String(
            CharArray(text.length) {
                when (val char = text[it]) {
                    'f' -> 'a'
                    'F' -> 'A'
                    else -> rotate(char)
                }
            },
        )

    /** The index of the last character of each group of letters or of digits in [text]. */
    fun groupEnds(text: String): List<Int> =
        text.indices.filter { index ->
            val char = text[index]
            char.isLetterOrDigit() && (index == text.lastIndex || !sameGroup(char, text[index + 1]))
        }

    // Nine becomes one, so that a number gets no leading zero. The next letter may be the same one in the other case, which
    // a check of the case rejects.
    private fun rotate(char: Char): Char =
        when {
            char == 'z' -> 'a'
            char == 'Z' -> 'A'
            char == '9' -> '1'
            !char.isLetterOrDigit() -> char
            sameGroup(char, char + 1) && !char.equals(char + 1, ignoreCase = true) -> char + 1
            sameGroup(char, char + 2) -> char + 2
            else -> char - 1
        }

    private fun nudged(
        text: String,
        group: Int,
        by: Int,
    ): String {
        val index = groupEnds(text).getOrNull(group) ?: return text
        val char = text[index]
        val other = char + by
        return if (sameGroup(char, other)) text.replaceRange(index, index + 1, other.toString()) else text
    }

    private fun sameGroup(
        first: Char,
        second: Char,
    ): Boolean = (first.isLetter() && second.isLetter()) || (first.isDigit() && second.isDigit())
}
