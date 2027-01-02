package knotary.architecture

/** The text scanning K-13's initializer inference reads: literals, calls, brackets, strings and comments. */
internal object CompanionText {
    private val numberLiteral =
        Regex(
            pattern =
                """^[+-]?(\d[\d_]*(\.\d[\d_]*)?([eE][+-]?\d+)?[fFdD]?|\d[\d_]*[uUlL]{1,2}|0[xX][\da-fA-F_]+[uUlL]{0,2}|0[bB][01_]+[uUlL]{0,2})$""",
        )
    private val numericExtension =
        Regex(
            pattern =
                """^[+-]?(\d[\d_]*(\.\d[\d_]*)?|0[xX][\da-fA-F_]+|0[bB][01_]+)[uUlL]{0,2}\.([A-Za-z_]\w*)(\(\))?$""",
        )
    private val primitiveConversions =
        setOf(
            "toByte",
            "toShort",
            "toInt",
            "toLong",
            "toFloat",
            "toDouble",
            "toChar",
            "toUByte",
            "toUShort",
            "toUInt",
            "toULong",
            "toString",
        )
    private val durationExtensions =
        setOf("nanoseconds", "microseconds", "milliseconds", "seconds", "minutes", "hours", "days")
    private val qualifiedName = Regex(pattern = """^[A-Za-z_][\w.]*$""")
    private val callHead = Regex(pattern = """^([A-Za-z_][\w.]*)\s*(<[^<>]*>)?\s*\(""")
    private val namedArgument = Regex(pattern = """^\s*[A-Za-z_]\w*\s*=(?!=)\s*""")

    internal fun isNumberLiteral(text: String): Boolean = numberLiteral.matches(input = text)

    /** A number literal followed by a conversion or a `kotlin.time` duration extension, both provably immutable. */
    internal fun isImmutableNumericExtension(text: String): Boolean {
        val match = numericExtension.matchEntire(input = text) ?: return false
        val name = match.groupValues[3]
        return name in primitiveConversions || name in durationExtensions
    }

    internal fun isQualifiedName(text: String): Boolean = qualifiedName.matches(input = text)

    internal fun stripNamedArgument(text: String): String = text.replaceFirst(regex = namedArgument, replacement = "")

    /** The name and argument text of the call that [text] starts with, or null when it starts with nothing callable. */
    internal fun leadingCall(text: String): Pair<String, String>? {
        val match = callHead.find(input = text) ?: return null
        val open = match.range.last
        val close = matchingBracket(text = text, open = open)
        if (close < 0) {
            return null
        }
        return match.groupValues[1] to text.substring(startIndex = open + 1, endIndex = close)
    }

    /** The initializer of a property's text: behind its first top-level `=`, or empty when it has none. */
    internal fun initializerOf(text: String): String {
        val equals = topLevelEquals(text = text)
        return if (equals < 0) {
            ""
        } else {
            text.substring(startIndex = equals + 1).trim()
        }
    }

    /** The head and the type arguments of a written type, without nullability. */
    internal fun splitType(text: String): Pair<String, List<String>> {
        val trimmed = text.trim()
        val open = trimmed.indexOf(char = '<')
        if (open < 0) {
            return trimmed.removeSuffix(suffix = "?").trim() to emptyList()
        }
        var depth = 0
        var close = -1
        for (i in open until trimmed.length) {
            when (trimmed[i]) {
                '<' -> depth += 1

                '>' -> {
                    depth -= 1
                    if (depth == 0) {
                        close = i
                        break
                    }
                }
            }
        }
        if (close < 0) {
            return trimmed to emptyList()
        }
        val head = trimmed.substring(startIndex = 0, endIndex = open).trim().removeSuffix(suffix = "?")
        return head to splitTopLevel(text = trimmed.substring(startIndex = open + 1, endIndex = close))
    }

    internal fun firstWord(text: String): String =
        text.substringBefore(delimiter = '<').trim().removeSuffix(suffix = "?")

    /** The parts of [text] between its top-level commas, strings, comments and brackets skipped. */
    internal fun splitTopLevel(text: String): List<String> = splitTopLevelOn(text = text, operator = ',')

    /** The parts of [text] around its top-level [operator], strings, comments and brackets skipped. */
    internal fun splitTopLevelOn(
        text: String,
        operator: Char,
    ): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"', '\'' -> i = skipLiteral(text = text, start = i)

                '/' -> i = skipComment(text = text, start = i)

                '(', '[', '{', '<' -> {
                    depth += 1
                    i += 1
                }

                ')', ']', '}' -> {
                    depth -= 1
                    i += 1
                }

                '>' -> {
                    if (depth > 0) {
                        depth -= 1
                    }
                    i += 1
                }

                '-' ->
                    i =
                        if (i + 1 < text.length && text[i + 1] == '>') {
                            i + 2
                        } else {
                            i + 1
                        }

                else -> {
                    if (text[i] == operator && depth == 0) {
                        parts += text.substring(startIndex = start, endIndex = i)
                        start = i + 1
                    }
                    i += 1
                }
            }
        }
        parts += text.substring(startIndex = start)
        return parts.map { part -> part.trim() }.filter { part -> part.isNotEmpty() }
    }

    /** The parts of [text] around its top-level ` to ` infix calls, strings, comments and brackets skipped. */
    internal fun splitInfix(text: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"', '\'' -> i = skipLiteral(text = text, start = i)

                '/' -> i = skipComment(text = text, start = i)

                '(', '[', '{', '<' -> {
                    depth += 1
                    i += 1
                }

                ')', ']', '}' -> {
                    depth -= 1
                    i += 1
                }

                '>' -> {
                    if (depth > 0) {
                        depth -= 1
                    }
                    i += 1
                }

                '-' ->
                    i =
                        if (i + 1 < text.length && text[i + 1] == '>') {
                            i + 2
                        } else {
                            i + 1
                        }

                ' ' -> {
                    if (depth == 0 && text.startsWith(prefix = " to ", startIndex = i)) {
                        parts += text.substring(startIndex = start, endIndex = i)
                        i += 4
                        start = i
                    } else {
                        i += 1
                    }
                }

                else -> i += 1
            }
        }
        parts += text.substring(startIndex = start)
        return parts.map { part -> part.trim() }.filter { part -> part.isNotEmpty() }
    }

    /** The first `=` outside strings, comments and brackets, or -1. */
    private fun topLevelEquals(text: String): Int {
        var depth = 0
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"', '\'' -> i = skipLiteral(text = text, start = i)

                '/' -> i = skipComment(text = text, start = i)

                '(', '[', '{', '<' -> {
                    depth += 1
                    i += 1
                }

                ')', ']', '}' -> {
                    depth -= 1
                    i += 1
                }

                '>' -> {
                    if (depth > 0) {
                        depth -= 1
                    }
                    i += 1
                }

                '-' ->
                    i =
                        if (i + 1 < text.length && text[i + 1] == '>') {
                            i + 2
                        } else {
                            i + 1
                        }

                '=' -> {
                    if (isTopLevelAssignment(text = text, i = i, depth = depth)) {
                        return i
                    }
                    i += 1
                }

                else -> i += 1
            }
        }
        return -1
    }

    /** Whether the `=` at [i] is a top-level assignment: depth zero, not `==`, not after `=!<>`. */
    private fun isTopLevelAssignment(
        text: String,
        i: Int,
        depth: Int,
    ): Boolean {
        if (depth != 0) {
            return false
        }
        if (i + 1 < text.length && text[i + 1] == '=') {
            return false
        }
        if (i > 0 && text[i - 1] in "=!<>") {
            return false
        }
        return true
    }

    /** Behind the bracket that closes the one opening at [open], strings and comments skipped, or -1. */
    private fun matchingBracket(
        text: String,
        open: Int,
    ): Int {
        val closing =
            when (text[open]) {
                '(' -> ')'
                '[' -> ']'
                '{' -> '}'
                else -> return -1
            }
        var depth = 0
        var i = open
        while (i < text.length) {
            when (text[i]) {
                '"', '\'' -> i = skipLiteral(text = text, start = i)

                '/' -> i = skipComment(text = text, start = i)

                else -> {
                    when (text[i]) {
                        text[open] -> depth += 1

                        closing -> {
                            depth -= 1
                            if (depth == 0) {
                                return i
                            }
                        }
                    }
                    i += 1
                }
            }
        }
        return -1
    }

    /** Behind the string or char literal that opens at [start]; a raw string closes at `"""` not followed by `"`. */
    private fun skipLiteral(
        text: String,
        start: Int,
    ): Int {
        if (text.startsWith(prefix = "\"\"\"", startIndex = start)) {
            var i = start + 3
            while (i < text.length) {
                if (text.startsWith(prefix = "\"\"\"", startIndex = i) &&
                    (i + 3 >= text.length || text[i + 3] != '"')
                ) {
                    return i + 3
                }
                i += 1
            }
            return text.length
        }
        val quote = text[start]
        var i = start + 1
        while (i < text.length) {
            when {
                text[i] == '\\' -> i += 2
                text[i] == quote -> return i + 1
                text[i] == '\n' -> return i
                else -> i += 1
            }
        }
        return text.length
    }

    /** Behind the comment that opens at [start], or [start] + 1 when none opens there. */
    private fun skipComment(
        text: String,
        start: Int,
    ): Int =
        when {
            text.startsWith(prefix = "//", startIndex = start) -> {
                val end = text.indexOf(char = '\n', startIndex = start)
                if (end < 0) {
                    text.length
                } else {
                    end
                }
            }

            text.startsWith(prefix = "/*", startIndex = start) -> {
                var depth = 1
                var i = start + 2
                while (i < text.length && depth > 0) {
                    when {
                        text.startsWith(prefix = "/*", startIndex = i) -> {
                            depth += 1
                            i += 2
                        }

                        text.startsWith(prefix = "*/", startIndex = i) -> {
                            depth -= 1
                            i += 2
                        }

                        else -> i += 1
                    }
                }
                i
            }

            else -> start + 1
        }
}
