package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.holdsDataUri

private const val FUNCTION_END = ")"
private const val COMMENT_START = "/*"
private const val COMMENT_END = "*/"
private const val IMPORTANT_KEYWORD = "important"
private const val CUSTOM_PROPERTY_PREFIX = "--"
private const val URL_FUNCTION = "url"
private const val DATA_SCHEME_NAME = "data"
private const val OPENING_BRACKETS = "(["
private const val CLOSING_BRACKETS = ")]"
private const val NAME_PUNCTUATION = "-_"
private const val PRELUDE_ENDS = "{};"
private const val DECLARATION_END = ";"
private const val HTML_COMMENT_START = "<!--"
private const val HTML_COMMENT_END = "-->"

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
    private val text: String = withoutComments(raw = raw)
    private val urls = UrlEnds(text = text)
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
                text.startsWith(prefix = HTML_COMMENT_START, startIndex = pos) -> pos += HTML_COMMENT_START.length
                text.startsWith(prefix = HTML_COMMENT_END, startIndex = pos) -> pos += HTML_COMMENT_END.length
                else -> return true
            }
        }
        return false
    }

    /** The next character, or `null` at the end. */
    internal fun peek(): Char? = text.getOrNull(index = pos)

    /** Go past the delimiter that [readUntil] or [skipUntil] stopped at, and return it; `null` at the end. */
    internal fun readDelimiter(): Char? = peek().also { pos++ }

    /** Read the text before the first of [delimiters], or before the end. */
    internal fun readUntil(
        delimiters: String,
        preserveWhitespace: Boolean = false,
    ): String {
        val start = pos
        skipUntil(delimiters = delimiters)
        val raw = text.substring(startIndex = start, endIndex = pos)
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
            isDataUriCut = isDataUriCut || (brackets == 0 && endsDataScheme(delimiter = c))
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
                    if (opensUrl(text = text, open = pos)) {
                        pos = urls.endOf(open = pos)
                    } else {
                        brackets++
                    }
                }

                ')', ']' -> {
                    brackets = maxOf(a = brackets - 1, b = 0)
                }

                '{', '}' -> {
                    if (brackets == 0) {
                        braces = bracesAfter(delimiter = c, open = braces)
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
     * caller to report. A name comes in lower case, unless it is that of a custom property (`--x`). A `font`
     * comes as the properties it sets.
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
            val name = readUntil(delimiters = nameEnd)
            var delimiter = readDelimiter()
            if (delimiter == ':') {
                val value = readUntil(delimiters = valueEnd)
                delimiter = readDelimiter()
                if (name.isNotEmpty()) {
                    declarations +=
                        declarationOf(name = name, value = value, followsDataUri = followsDataUri).longhands()
                }
            }
        } while (delimiter == ';')
        return declarations.sortedBy { it.important }
    }

    /** Stop at the end of the string that starts here. */
    private fun skipString(spansLines: Boolean) {
        val start = pos
        pos = endOfString(text = text, start = start, spansLines = spansLines)
        val content = text.substring(startIndex = start + 1, endIndex = pos)
        val isWhole =
            text.getOrNull(index = pos) == text[start] &&
                content.trimStart().startsWith(prefix = "$DATA_SCHEME_NAME:", ignoreCase = true)
        isDataUriCut = isDataUriCut || (!isWhole && content.holdsDataUri())
    }

    /** Whether the [delimiter] at [pos] ends the scheme of a data URI. */
    private fun endsDataScheme(delimiter: Char): Boolean {
        val start = pos - DATA_SCHEME_NAME.length
        return delimiter == ':' &&
            text.regionMatches(
                thisOffset = start,
                other = DATA_SCHEME_NAME,
                otherOffset = 0,
                length = DATA_SCHEME_NAME.length,
                ignoreCase = true,
            )
    }
}

/** How many braces are open after [delimiter] when [open] were before it. */
private fun bracesAfter(
    delimiter: Char,
    open: Int,
): Int =
    when (delimiter) {
        '{' -> open + 1
        '}' -> maxOf(a = open - 1, b = 0)
        else -> open
    }

private fun declarationOf(
    name: String,
    value: String,
    followsDataUri: Boolean,
): StyleDeclaration {
    val property =
        if (name.startsWith(prefix = CUSTOM_PROPERTY_PREFIX)) {
            name
        } else {
            name.lowercase()
        }
    if (value.endsWith(suffix = IMPORTANT_KEYWORD, ignoreCase = true)) {
        val marked = value.dropLast(n = IMPORTANT_KEYWORD.length).trimEnd()
        if (marked.endsWith(char = '!')) {
            return StyleDeclaration(
                property = property,
                value = marked.dropLast(n = 1).trimEnd(),
                important = true,
                followsDataUri = followsDataUri,
            )
        }
    }
    return StyleDeclaration(property = property, value = value, important = false, followsDataUri = followsDataUri)
}

/**
 * [raw] without its comments. In quotes there are none, and in an unquoted `url(...)` CSS knows none
 * either: a comment marker inside one is ordinary text, so it stays and the reference keeps it.
 *
 * A comment between `@` and the block of an at-rule leaves a space, because it separates words there, and so
 * does one between two characters of names or numbers, which are no longer one word. Elsewhere in a selector a
 * space would say something else.
 */
private fun withoutComments(raw: String): String {
    if (COMMENT_START !in raw) {
        return raw
    }
    val out = StringBuilder(raw.length)
    val urls = UrlEnds(text = raw)
    var copied = 0
    var pos = 0
    var brackets = 0
    var urlEnd = 0
    var commentEnd = 0
    var commentGap = ""
    while (pos < raw.length) {
        val c = raw[pos]
        commentGap = commentGapAfter(c = c, before = commentGap)
        if (raw.startsWith(prefix = COMMENT_START, startIndex = pos)) {
            commentEnd = endOfComment(text = raw, start = pos, known = commentEnd)
            if (pos >= urlEnd) {
                out.append(raw, copied, pos)
                out.append(
                    gapBetween(before = out.lastOrNull(), after = raw.getOrNull(index = commentEnd), gap = commentGap),
                )
                copied = commentEnd
                pos = commentEnd
            } else {
                pos++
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
                pos = endOfString(text = raw, start = pos, spansLines = brackets > 0)
            }

            opensUrl(text = raw, open = pos) -> {
                urlEnd = urls.endOf(open = pos)
            }

            c in OPENING_BRACKETS -> {
                brackets++
            }

            c in CLOSING_BRACKETS -> {
                brackets = maxOf(a = brackets - 1, b = 0)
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

/** What a comment between [before] and [after] leaves: a space where they would become one word or number, else [gap]. */
private fun gapBetween(
    before: Char?,
    after: Char?,
    gap: String,
): String =
    if (before != null && after != null && canBeInName(c = before) && canBeInName(c = after)) {
        " "
    } else {
        gap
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
    val end = text.indexOf(string = COMMENT_END, startIndex = content)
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
                pos = consumeCssEscape(text = text, start = pos)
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

/** [value] with the quote and the brackets that are still open at its end closed, as CSS says. */
internal fun withEndClosed(value: String): String {
    if ('(' !in value) {
        return value
    }
    val urls = UrlEnds(text = value)
    var open = 0
    var quote = ""
    var pos = 0
    while (pos < value.length) {
        when (value[pos]) {
            '(' -> {
                open++
                if (opensUrl(text = value, open = pos)) {
                    // The next turn finds the closing one.
                    pos = urls.endOf(open = pos) - 1
                }
            }

            ')' -> {
                open--
            }

            '"', '\'' -> {
                val start = pos
                pos = endOfString(text = value, start = start, spansLines = true)
                if (pos == value.length) {
                    quote = value[start].toString()
                }
            }
        }
        pos++
    }
    return if (open > 0) {
        value + quote + FUNCTION_END.repeat(n = open)
    } else {
        value
    }
}

/** Whether [c] can be in a name, such as that of a function or of an at-rule. */
internal fun canBeInName(c: Char): Boolean = c.isLetterOrDigit() || c in NAME_PUNCTUATION

/** Whether a `url(...)` without quotes, in which quotes are ordinary characters, has its opening parenthesis at [open]. */
private fun opensUrl(
    text: String,
    open: Int,
): Boolean {
    val start = open - URL_FUNCTION.length
    val isUrl =
        text[open] == '(' &&
            text.regionMatches(
                thisOffset = start,
                other = URL_FUNCTION,
                otherOffset = 0,
                length = URL_FUNCTION.length,
                ignoreCase = true,
            )
    val before = text.getOrNull(index = start - 1)
    if (!isUrl || (before != null && canBeInName(c = before))) {
        return false
    }
    var pos = open + 1
    while (pos < text.length && text[pos].isWhitespace()) {
        pos++
    }
    val first = text.getOrNull(index = pos)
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
                    firstEnd = minOf(a = firstEnd, b = pos)
                }
            }
            pos++
        }
        isBalanced = false
        return firstEnd
    }
}
