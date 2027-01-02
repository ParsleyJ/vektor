package knotary.architecture

/**
 * Strips Kotlin comments and string/char literals with spaces while preserving exact offsets and newlines,
 * so textual rule scans never false-positive on comments or string constants (FV-04).
 */
public object Blank {
    private val quotedWord = Regex(pattern = "`\\w+`")

    /**
     * A name in backticks stays if it's a word, so nothing is found in what a test is called, or always with
     * [keepNames]. With [keepTemplates], the code of each `${ }` template stays in the strings that are blanked.
     */
    public fun strip(
        source: String,
        keepStrings: Boolean = false,
        keepTemplates: Boolean = false,
        keepNames: Boolean = false,
    ): String {
        val out =
            CharArray(size = source.length) { idx ->
                if (source[idx] == '\n') {
                    '\n'
                } else {
                    ' '
                }
            }
        var i = 0
        while (i < source.length) {
            val start = i
            i = endOfPart(source = source, start = start)
            val isKept =
                when (source[start]) {
                    '"', '\'' -> keepStrings
                    '/' -> i == start + 1
                    '`' -> keepNames || quotedWord.matches(input = source.substring(startIndex = start, endIndex = i))
                    else -> true
                }
            if (isKept) {
                source.toCharArray(destination = out, destinationOffset = start, startIndex = start, endIndex = i)
            } else if (keepTemplates && source[start] == '"') {
                copyTemplates(source = source, start = start, end = i, out = out)
            }
        }
        return String(chars = out)
    }

    /**
     * [source] with its line and block comments replaced by spaces, offsets and newlines kept: strings, char
     * literals and backticked names stay as they are.
     */
    public fun commentsOff(source: String): String {
        val out =
            CharArray(size = source.length) { idx ->
                if (source[idx] == '\n') {
                    '\n'
                } else {
                    ' '
                }
            }
        var i = 0
        while (i < source.length) {
            val start = i
            i = endOfPart(source = source, start = start)
            val isComment =
                source.startsWith(prefix = "//", startIndex = start) ||
                    source.startsWith(prefix = "/*", startIndex = start)
            if (!isComment) {
                source.toCharArray(destination = out, destinationOffset = start, startIndex = start, endIndex = i)
            }
        }
        return String(chars = out)
    }

    public fun lineOf(
        source: String,
        offset: Int,
    ): Int {
        val bounded = offset.coerceIn(minimumValue = 0, maximumValue = source.length)
        var line = 1
        var i = 0
        while (i < bounded) {
            if (source[i] == '\n') {
                line += 1
            }
            i += 1
        }
        return line
    }

    /** Copies into [out] the code of the templates of the string from [start] to [end], itself stripped. */
    private fun copyTemplates(
        source: String,
        start: Int,
        end: Int,
        out: CharArray,
    ) {
        val raw = source.startsWith(prefix = "\"\"\"", startIndex = start)
        var i = start + 1
        while (i < end) {
            i =
                when {
                    !raw && source[i] == '\\' -> i + 2

                    source.startsWith(prefix = "\${", startIndex = i) -> {
                        val template = skipTemplate(source = source, start = i)
                        strip(source = source.substring(startIndex = i, endIndex = template), keepTemplates = true)
                            .toCharArray(destination = out, destinationOffset = i)
                        template
                    }

                    else -> i + 1
                }
        }
    }

    /** Behind the `}` that closes the template whose `${` begins at [start]. */
    private fun skipTemplate(
        source: String,
        start: Int,
    ): Int {
        var i = start + 2
        var depth = 1
        while (i < source.length && depth > 0) {
            i =
                when (source[i]) {
                    '{' -> {
                        depth += 1
                        i + 1
                    }

                    '}' -> {
                        depth -= 1
                        i + 1
                    }

                    else -> endOfPart(source = source, start = i)
                }
        }
        return i
    }

    /** Behind the comment, literal or quoted name that begins at [start], else behind that one character. */
    private fun endOfPart(
        source: String,
        start: Int,
    ): Int =
        when {
            source.startsWith(prefix = "//", startIndex = start) -> skipLine(source = source, start = start)
            source.startsWith(prefix = "/*", startIndex = start) -> skipBlockComment(source = source, start = start)
            source.startsWith(prefix = "\"\"\"", startIndex = start) -> skipRawString(source = source, start = start)
            source[start] in "\"'`" -> skipQuoted(source = source, start = start, quote = source[start])
            else -> start + 1
        }

    private fun skipLine(
        source: String,
        start: Int,
    ): Int {
        val end = source.indexOf(char = '\n', startIndex = start)
        return if (end < 0) {
            source.length
        } else {
            end
        }
    }

    private fun skipBlockComment(
        source: String,
        start: Int,
    ): Int {
        var i = start + 2
        var depth = 1
        val n = source.length
        while (i < n && depth > 0) {
            when {
                source.startsWith(prefix = "/*", startIndex = i) -> {
                    depth += 1
                    i += 2
                }

                source.startsWith(prefix = "*/", startIndex = i) -> {
                    depth -= 1
                    i += 2
                }

                else -> {
                    i += 1
                }
            }
        }
        return i
    }

    private fun skipRawString(
        source: String,
        start: Int,
    ): Int {
        var i = start + 3
        val n = source.length
        while (i < n) {
            if (source.startsWith(prefix = "\${", startIndex = i)) {
                i = skipTemplate(source = source, start = i)
            } else if (source.startsWith(prefix = "\"\"\"", startIndex = i)) {
                i += 3
                while (i < n && source[i] == '"') {
                    i += 1
                }
                return i
            } else {
                i += 1
            }
        }
        return n
    }

    private fun skipQuoted(
        source: String,
        start: Int,
        quote: Char,
    ): Int {
        var i = start + 1
        val n = source.length
        var end = -1
        while (i < n && end < 0) {
            if (source[i] == '\\') {
                i += 2
            } else if (quote == '"' && source.startsWith(prefix = "\${", startIndex = i)) {
                i = skipTemplate(source = source, start = i)
            } else if (source[i] == quote) {
                end = i + 1
            } else if (source[i] == '\n') {
                end = i
            } else {
                i += 1
            }
        }
        return if (end < 0) {
            n
        } else {
            end
        }
    }
}
