package com.parsleyj.vektor.parser.internal.inbound.svg.css

private const val CR_LF = "\r\n"
private const val DECIMAL_DIGIT_COUNT = 10
private const val CSS_HEX_RADIX = 16
private const val MAX_ESCAPE_HEX_DIGITS = 6
private const val MAX_UNICODE_CODE_POINT = 0x10FFFF
private const val SURROGATE_PAYLOAD_BITS = 10
private const val SURROGATE_PAYLOAD_MASK = 0x3FF
private const val REPLACEMENT_CHARACTER = '\uFFFD'

/** [text] with every escape replaced by the character it stands for. */
internal fun decodeCssEscapes(text: String): String {
    val firstEscape = text.indexOf(char = '\\')
    if (firstEscape < 0) {
        return text
    }
    return buildString {
        append(text, 0, firstEscape)
        var pos = firstEscape
        while (pos < text.length) {
            if (text[pos] == '\\') {
                pos = consumeCssEscape(text = text, start = pos, out = this)
            } else {
                append(text[pos++])
            }
        }
    }
}

/** Consume the escape at [start], optionally appending its decoded value to [out]. */
internal fun consumeCssEscape(
    text: String,
    start: Int,
    out: StringBuilder? = null,
): Int {
    val first = start + 1
    val escaped = text.getOrNull(index = first)
    if (escaped == null) {
        out?.append(REPLACEMENT_CHARACTER)
        return first
    }
    val newline = cssNewlineLength(text = text, pos = first)
    if (newline > 0) {
        return first + newline
    }
    var end = first
    var code = 0
    while (end - first < MAX_ESCAPE_HEX_DIGITS && end < text.length) {
        val digit =
            when (val c = text[end]) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + DECIMAL_DIGIT_COUNT
                in 'A'..'F' -> c - 'A' + DECIMAL_DIGIT_COUNT
                else -> break
            }
        code = code * CSS_HEX_RADIX + digit
        end++
    }
    if (end == first) {
        out?.append(escaped)
        return first + 1
    }
    out?.appendCssCodePoint(code = code)
    return when (text.getOrNull(index = end)) {
        ' ', '\t' -> end + 1
        else -> end + cssNewlineLength(text = text, pos = end)
    }
}

/**
 * The index of the first [delimiter] in [text] that no backslash escape covers, or [text.length] when there
 * is none: an escaped delimiter is text, not an end.
 */
internal fun endOfUnescaped(
    text: String,
    delimiter: Char,
): Int {
    var pos = 0
    while (pos < text.length) {
        when (text[pos]) {
            delimiter -> {
                return pos
            }

            '\\' -> {
                pos = consumeCssEscape(text = text, start = pos)
            }

            else -> {
                pos++
            }
        }
    }
    return text.length
}

/** CSS input preprocessing treats CRLF as one newline. */
internal fun cssNewlineLength(
    text: String,
    pos: Int,
): Int =
    when {
        text.startsWith(prefix = CR_LF, startIndex = pos) -> CR_LF.length

        text.getOrNull(index = pos) == '\n' || text.getOrNull(index = pos) == '\r' ||
            text.getOrNull(index = pos) == '\u000C' -> 1

        else -> 0
    }

private fun StringBuilder.appendCssCodePoint(code: Int) {
    when {
        code == 0 || code > MAX_UNICODE_CODE_POINT || code in Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code -> {
            append(REPLACEMENT_CHARACTER)
        }

        code <= Char.MAX_VALUE.code -> {
            append(code.toChar())
        }

        else -> {
            val payload = code - Char.MAX_VALUE.code - 1
            append((Char.MIN_HIGH_SURROGATE.code + (payload shr SURROGATE_PAYLOAD_BITS)).toChar())
            append((Char.MIN_LOW_SURROGATE.code + (payload and SURROGATE_PAYLOAD_MASK)).toChar())
        }
    }
}
