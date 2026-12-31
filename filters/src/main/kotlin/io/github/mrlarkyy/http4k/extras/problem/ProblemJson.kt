package io.github.mrlarkyy.http4k.extras.problem

internal fun Problem.toJson(): String =
    buildString {
        append("{\"type\":")
        appendJsonString(type.toString())
        append(",\"title\":")
        appendJsonString(title)
        append(",\"status\":").append(status.code)
        detail?.let {
            append(",\"detail\":")
            appendJsonString(it)
        }
        instance?.let {
            append(",\"instance\":")
            appendJsonString(it.toString())
        }
        append('}')
    }

private fun StringBuilder.appendJsonString(value: String) {
    append('"')
    for (char in value) {
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char < ' ') appendUnicodeEscape(char) else append(char)
        }
    }
    append('"')
}

private fun StringBuilder.appendUnicodeEscape(char: Char) {
    append("\\u").append(char.code.toString(16).padStart(4, '0'))
}
