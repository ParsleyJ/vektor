package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.holdsDataUri

private const val COMMENT_START = "/*"
private const val COMMENT_END = "*/"
private const val IMPORTANT_KEYWORD = "important"
private const val CUSTOM_PROPERTY_PREFIX = "--"
private const val URL_FUNCTION = "url"
private const val DATA_SCHEME_NAME = "data"
private const val OPENING_BRACKETS = "(["
private const val CLOSING_BRACKETS = ")]"
private const val NAME_PUNCTUATION = "-_"
private const val CR_LF = "\r\n"
private const val PRELUDE_ENDS = "{};"
private const val DECLARATION_END = ";"
private const val HTML_COMMENT_START = "<!--"
private const val HTML_COMMENT_END = "-->"
private const val DECIMAL_DIGIT_COUNT = 10
private const val CSS_HEX_RADIX = 16
private const val MAX_ESCAPE_HEX_DIGITS = 6
private const val MAX_UNICODE_CODE_POINT = 0x10FFFF
private const val SURROGATE_PAYLOAD_BITS = 10
private const val SURROGATE_PAYLOAD_MASK = 0x3FF
private const val REPLACEMENT_CHARACTER = '\uFFFD'

internal const val QUOTES: String = "\"'"

/** Ends the block of a rule or of an at-rule. */
internal const val BLOCK_END: String = "}"

/**
 * Reads a style text (a `style` attribute, a whole style sheet or one value) piece by piece, without its comments.
 *
 * A delimiter in quotes, in round or square brackets, in braces or after a backslash is text, so a data URI
 * stays in one piece. What is still open at the end of the text ends there; a quote outside brackets ends at
 * the end of its line too, and see [UrlEnds] for `url(`.
 */
internal class CssScanner(
    raw: String,
) {
    private val text: String = withoutComments(raw)
    private val urls = UrlEnds(text)
    private var pos = 0

    /**
     * Whether a data URI before [pos] can have been cut by a delimiter of its own: it is not in quotes or
     * `url(...)`, or its string has no end or starts before it.
     */
    internal var isDataUriCut: Boolean = false
        private set

    /** Skip blanks and the `<!--` and `-->` around a sheet; whether there is more to read. */
    internal fun skipBlanks(): Boolean {
        while (pos < text.length) {
            when {
                text[pos].isWhitespace() -> pos++
                text.startsWith(HTML_COMMENT_START, pos) -> pos += HTML_COMMENT_START.length
                text.startsWith(HTML_COMMENT_END, pos) -> pos += HTML_COMMENT_END.length
                else -> return true
            }
        }
        return false
    }

    /** The next character, or `null` at the end. */
    internal fun peek(): Char? = text.getOrNull(pos)

    /** Go past the delimiter that [readUntil] or [skipUntil] stopped at, and return it; `null` at the end. */
    internal fun readDelimiter(): Char? = peek().also { pos++ }

    /** Read the text before the first of [delimiters], or before the end. */
    internal fun readUntil(
        delimiters: String,
        preserveWhitespace: Boolean = false,
    ): String {
        val start = pos
        skipUntil(delimiters)
        val raw = text.substring(start, pos)
        return if (preserveWhitespace) {
            raw
        } else {
            raw.trim()
        }
    }

    /** Skip the text before the first of [delimiters], or before the end. */
    internal fun skipUntil(delimiters: String) {
        var brackets = 0
        var braces = 0
        while (pos < text.length) {
            val c = text[pos]
            isDataUriCut = isDataUriCut || (brackets == 0 && endsDataScheme(c))
            if (brackets == 0 && braces == 0 && c in delimiters) {
                return
            }
            when (c) {
                '"', '\'' -> {
                    skipString(spansLines = brackets > 0)
                }

                '\\' -> {
                    pos++
                }

                '(', '[' -> {
                    if (opensUrl(text, pos)) {
                        pos = urls.endOf(pos)
                    } else {
                        brackets++
                    }
                }

                ')', ']' -> {
                    brackets = maxOf(brackets - 1, 0)
                }

                '{', '}' -> {
                    if (brackets == 0) {
                        braces = bracesAfter(c, braces)
                    }
                }
            }
            pos++
        }
        pos = text.length
    }

    /**
     * Read declarations up to the end of the text or, [in a block][isBlock], up to and with its closing brace.
     * They come in the order in which they apply: the `!important` ones last.
     *
     * Only what has no `:` or no name is dropped; an unknown name or a value that cannot be read is for the
     * caller to report. A name comes in lower case, unless it is that of a custom property (`--x`).
     */
    internal fun readDeclarations(isBlock: Boolean): List<StyleDeclaration> {
        val valueEnd =
            if (isBlock) {
                DECLARATION_END + BLOCK_END
            } else {
                DECLARATION_END
            }
        val nameEnd = ":$valueEnd"
        val declarations = mutableListOf<StyleDeclaration>()
        do {
            val followsDataUri = isDataUriCut
            val name = readUntil(nameEnd)
            var delimiter = readDelimiter()
            if (delimiter == ':') {
                val value = readUntil(valueEnd)
                delimiter = readDelimiter()
                if (name.isNotEmpty()) {
                    declarations += declarationOf(name, value, followsDataUri)
                }
            }
        } while (delimiter == ';')
        return declarations.sortedBy { it.important }
    }

    /** Stop at the end of the string that starts here. */
    private fun skipString(spansLines: Boolean) {
        val start = pos
        pos = endOfString(text, start, spansLines)
        val content = text.substring(start + 1, pos)
        val isWhole = text.getOrNull(pos) == text[start] && content.trimStart().startsWith("$DATA_SCHEME_NAME:", ignoreCase = true)
        isDataUriCut = isDataUriCut || (!isWhole && content.holdsDataUri())
    }

    /** Whether the [delimiter] at [pos] ends the scheme of a data URI. */
    private fun endsDataScheme(delimiter: Char): Boolean {
        val start = pos - DATA_SCHEME_NAME.length
        return delimiter == ':' && text.regionMatches(start, DATA_SCHEME_NAME, 0, DATA_SCHEME_NAME.length, ignoreCase = true)
    }
}

/** How many braces are open after [delimiter] when [open] were before it. */
private fun bracesAfter(
    delimiter: Char,
    open: Int,
): Int =
    when (delimiter) {
        '{' -> open + 1
        '}' -> maxOf(open - 1, 0)
        else -> open
    }

private fun declarationOf(
    name: String,
    value: String,
    followsDataUri: Boolean,
): StyleDeclaration {
    val property =
        if (name.startsWith(CUSTOM_PROPERTY_PREFIX)) {
            name
        } else {
            name.lowercase()
        }
    if (value.endsWith(IMPORTANT_KEYWORD, ignoreCase = true)) {
        val marked = value.dropLast(IMPORTANT_KEYWORD.length).trimEnd()
        if (marked.endsWith('!')) {
            return StyleDeclaration(property, marked.dropLast(1).trimEnd(), important = true, followsDataUri)
        }
    }
    return StyleDeclaration(property, value, important = false, followsDataUri)
}

/**
 * [raw] without its comments. In quotes there are none. In `url(...)` CSS knows none either, but one that
 * ends before the closing parenthesis goes, so that it cannot hide a data URI from the messages.
 *
 * A comment between `@` and the block of an at-rule leaves a space, because it separates words there. In a
 * selector a space would say something else.
 */
private fun withoutComments(raw: String): String {
    if (COMMENT_START !in raw) {
        return raw
    }
    val out = StringBuilder(raw.length)
    val urls = UrlEnds(raw)
    var copied = 0
    var pos = 0
    var brackets = 0
    var urlEnd = 0
    var commentEnd = 0
    var commentGap = ""
    while (pos < raw.length) {
        val c = raw[pos]
        commentGap = commentGapAfter(c, commentGap)
        if (raw.startsWith(COMMENT_START, pos)) {
            commentEnd = endOfComment(raw, pos, commentEnd)
            if (pos >= urlEnd || commentEnd <= urlEnd) {
                out.append(raw, copied, pos).append(commentGap)
                copied = commentEnd
                pos = commentEnd
            } else {
                pos = urlEnd
            }
            continue
        }
        when {
            c == '\\' -> {
                pos++
            }

            pos < urlEnd -> {
                Unit
            }

            c in QUOTES -> {
                pos = endOfString(raw, pos, spansLines = brackets > 0)
            }

            opensUrl(raw, pos) -> {
                urlEnd = urls.endOf(pos)
            }

            c in OPENING_BRACKETS -> {
                brackets++
            }

            c in CLOSING_BRACKETS -> {
                brackets = maxOf(brackets - 1, 0)
            }
        }
        pos++
    }
    return out.append(raw, copied, raw.length).toString()
}

/** What a comment after [c] leaves: a space from the `@` of an at-rule to its block, else what it left [before]. */
private fun commentGapAfter(
    c: Char,
    before: String,
): String =
    when (c) {
        '@' -> " "
        in PRELUDE_ENDS -> ""
        else -> before
    }

/** Where the comment that starts at [start] ends. [known] is the end of an earlier one: a long search is made once. */
private fun endOfComment(
    text: String,
    start: Int,
    known: Int,
): Int {
    val content = start + COMMENT_START.length
    if (known - COMMENT_END.length >= content) {
        return known
    }
    val end = text.indexOf(COMMENT_END, content)
    return if (end < 0) {
        text.length
    } else {
        end + COMMENT_END.length
    }
}

/**
 * The index of the quote that closes the string at [start], or of the line break or the end of [text] that
 * cuts it. A backslash before a line break, a CR LF too, continues the string.
 */
internal fun endOfString(
    text: String,
    start: Int,
    spansLines: Boolean,
): Int {
    var pos = start + 1
    while (pos < text.length) {
        when (text[pos]) {
            text[start] -> {
                return pos
            }

            '\\' -> {
                pos = consumeCssEscape(text, pos)
                continue
            }

            '\n', '\r', '\u000C' -> {
                if (!spansLines) {
                    return pos
                }
            }
        }
        pos++
    }
    return text.length
}

/** Whether [c] can be in a name, such as that of a function or of an at-rule. */
internal fun canBeInName(c: Char): Boolean = c.isLetterOrDigit() || c in NAME_PUNCTUATION

/** Consume the escape at [start], optionally appending its decoded value to [out]. */
internal fun consumeCssEscape(
    text: String,
    start: Int,
    out: StringBuilder? = null,
): Int {
    val first = start + 1
    val escaped = text.getOrNull(first)
    if (escaped == null) {
        out?.append(REPLACEMENT_CHARACTER)
        return first
    }
    val newline = cssNewlineLength(text, first)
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
    out?.appendCssCodePoint(code)
    return when (text.getOrNull(end)) {
        ' ', '\t' -> end + 1
        else -> end + cssNewlineLength(text, end)
    }
}

/** CSS input preprocessing treats CRLF as one newline. */
internal fun cssNewlineLength(
    text: String,
    pos: Int,
): Int =
    when {
        text.startsWith(CR_LF, pos) -> CR_LF.length
        text.getOrNull(pos) == '\n' || text.getOrNull(pos) == '\r' || text.getOrNull(pos) == '\u000C' -> 1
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

/** Whether a `url(...)` without quotes, in which quotes are ordinary characters, has its opening parenthesis at [open]. */
private fun opensUrl(
    text: String,
    open: Int,
): Boolean {
    val start = open - URL_FUNCTION.length
    val isUrl = text[open] == '(' && text.regionMatches(start, URL_FUNCTION, 0, URL_FUNCTION.length, ignoreCase = true)
    val before = text.getOrNull(start - 1)
    if (!isUrl || (before != null && canBeInName(before))) {
        return false
    }
    var pos = open + 1
    while (pos < text.length && text[pos].isWhitespace()) {
        pos++
    }
    val first = text.getOrNull(pos)
    return first != '"' && first != '\''
}

/**
 * Finds the ends of the `url(...)` in [text] that have no quotes.
 *
 * One ends at the parenthesis that closes it, so that a data URI may hold a balanced pair. When none does, it
 * ends at its first `)`, as CSS says, and so does every later one in the same [text]: only the first such search
 * reads on to the end of the text.
 */
internal class UrlEnds(
    private val text: CharSequence,
) {
    private var isBalanced = true

    /** The index of the parenthesis that ends the `url(` whose own one is at [open], or the end of the text. */
    internal fun endOf(open: Int): Int {
        var firstEnd = text.length
        var depth = 0
        var pos = open
        while (pos < text.length) {
            when (text[pos]) {
                '\\' -> {
                    pos++
                }

                '(' -> {
                    depth++
                }

                ')' -> {
                    depth--
                    if (depth == 0 || !isBalanced) {
                        return pos
                    }
                    firstEnd = minOf(firstEnd, pos)
                }
            }
            pos++
        }
        isBalanced = false
        return firstEnd
    }
}
