package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoAnnotationDeclaration
import com.lemonappdev.konsist.api.declaration.KoBaseDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoImportDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.KoPackageDeclaration
import com.lemonappdev.konsist.api.declaration.KoParentDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.provider.KoTextProvider
import java.io.File

/**
 * `GV-03`: what a committed generated Kotlin file may hold. Comments and KDoc are taken out first, and `@file:`
 * annotations are allowed. Every property initializer is literal data — `null`, a number with an optional sign or
 * decimal point, a string without a template (`$` followed by a letter, `_`, a backtick or `{`), or a call to
 * `listOf`, `setOf`, `mapOf`, `arrayOf`, a primitive or unsigned `*ArrayOf`, `emptyList`, `emptySet`, `emptyMap`,
 * `Pair` or `to`, with optional type arguments, whose arguments are literal data in turn — and nothing else is
 * declared: no `var`, no delegate, no getter, no function, class or `init` block. An `object` may hold such
 * properties, and its supertypes take no arguments and no `by`.
 */
internal object LiteralData {
    private val NUMBER: Regex =
        Regex(
            pattern =
                """(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|(?:\d[\d_]*(?:\.[\d_]*)?|\.\d[\d_]*)(?:[eE][+-]?\d+)?)[uUlLfF]{0,2}""",
        )
    private val CALL: Regex =
        Regex(pattern = """(\w+)\s*(?:<[^>]*>)?\s*\((.*)\)""", option = RegexOption.DOT_MATCHES_ALL)
    private val NAMED: Regex = Regex(pattern = """(\w+)\s*=\s*(.*)""", option = RegexOption.DOT_MATCHES_ALL)
    private val COMMA: Regex = Regex(pattern = ",")
    private val TO: Regex = Regex(pattern = """\s+to\s+""")
    private val CALLS: Set<String> =
        setOf(
            "listOf",
            "setOf",
            "mapOf",
            "arrayOf",
            "emptyList",
            "emptySet",
            "emptyMap",
            "Pair",
            "intArrayOf",
            "longArrayOf",
            "shortArrayOf",
            "byteArrayOf",
            "doubleArrayOf",
            "floatArrayOf",
            "charArrayOf",
            "booleanArrayOf",
            "ubyteArrayOf",
            "ushortArrayOf",
            "uintArrayOf",
            "ulongArrayOf",
        )

    /** The offences of [file] against the data-only shape, without its path. */
    public fun offences(file: KoFileDeclaration): List<String> =
        file.declarations(includeNested = false, includeLocal = false).flatMap { declaration ->
            offences(declaration = declaration)
        }

    /** The offences of the Kotlin file at [file], read from its own folder and matched by its whole path. */
    public fun offencesIn(file: File): List<String> {
        val target = file.canonicalFile
        val parsed =
            Konsist
                .scopeFromExternalDirectory(absolutePath = file.parentFile.absolutePath)
                .files
                .firstOrNull { candidate -> File(candidate.path).canonicalFile == target }
        return if (parsed == null) {
            listOf(element = "cannot be read as Kotlin")
        } else {
            offences(file = parsed)
        }
    }

    /** Whether [text] is literal data, as `GV-03` allows it in a generated Kotlin file. */
    public fun isLiteralData(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return false
        }
        if (trimmed == "null") {
            return true
        }
        if (trimmed.startsWith(prefix = "-") || trimmed.startsWith(prefix = "+")) {
            return isNumber(text = trimmed.substring(startIndex = 1).trim())
        }
        return isNumber(text = trimmed) || isString(text = trimmed) || isChar(text = trimmed) ||
            trimmed == "true" || trimmed == "false" || isCall(text = trimmed) || isTo(text = trimmed)
    }

    private fun offences(declaration: KoBaseDeclaration): List<String> =
        when (declaration) {
            is KoPropertyDeclaration -> propertyOffences(property = declaration)

            is KoObjectDeclaration -> objectOffences(objectDeclaration = declaration)

            is KoAnnotationDeclaration -> {
                if (declaration.text.trimStart().startsWith(prefix = "@file:")) {
                    emptyList()
                } else {
                    listOf(element = "'${text(declaration = declaration)}' is code, not data")
                }
            }

            is KoPackageDeclaration, is KoImportDeclaration -> emptyList()

            else -> listOf(element = "'${text(declaration = declaration)}' is code, not data")
        }

    private fun objectOffences(objectDeclaration: KoObjectDeclaration): List<String> =
        objectDeclaration.parents().flatMap { parent ->
            supertypeOffences(objectDeclaration = objectDeclaration, parent = parent)
        } +
            objectDeclaration.declarations(includeNested = false, includeLocal = false).flatMap { inner ->
                offences(declaration = inner)
            }

    private fun supertypeOffences(
        objectDeclaration: KoObjectDeclaration,
        parent: KoParentDeclaration,
    ): List<String> =
        when {
            parent.hasArguments() ->
                listOf(
                    element = "${objectDeclaration.name} has a supertype with arguments, which is code",
                )

            parent.delegateName != null ->
                listOf(
                    element = "${objectDeclaration.name} delegates to its supertype, which is code",
                )

            else -> emptyList()
        }

    private fun text(declaration: KoBaseDeclaration): String =
        (declaration as? KoTextProvider)?.text ?: declaration.toString()

    /** One offence at most: the first way [property] is not data. */
    private fun propertyOffences(property: KoPropertyDeclaration): List<String> {
        val text = Blank.commentsOff(source = property.text)
        val value = initializer(text = text)
        val problem =
            when {
                !property.isVal -> "'var ${property.name}' is not data"
                property.delegateName != null -> "'${property.name}' is delegated, and a delegate is code"
                property.hasGetter -> "'${property.name}' has a getter, and a getter is code"
                value == null -> "'${property.name}' has no initializer"
                !isLiteralData(text = value) -> "'${property.name} = $value' is not literal data"
                else -> null
            }
        return if (problem == null) {
            emptyList()
        } else {
            listOf(element = problem)
        }
    }

    /** The initializer of [text]: the text behind its first top-level `=`, or null when it has none. */
    private fun initializer(text: String): String? {
        var depth = 0
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"' -> i = stringEnd(text = text, start = i)

                '\'' -> i = charEnd(text = text, start = i)

                '`' -> i = backtickEnd(text = text, start = i)

                '(', '[', '{' -> {
                    depth += 1
                    i += 1
                }

                ')', ']', '}' -> {
                    depth -= 1
                    i += 1
                }

                '=' -> {
                    if (depth == 0) {
                        return text.substring(startIndex = i + 1).trim()
                    }
                    i += 1
                }

                else -> i += 1
            }
        }
        return null
    }

    /** The index behind the backtick name that starts at [start], or [text]'s length when it is not closed. */
    private fun backtickEnd(
        text: String,
        start: Int,
    ): Int {
        val close = text.indexOf(string = "`", startIndex = start + 1)
        return if (close < 0) {
            text.length
        } else {
            close + 1
        }
    }

    private fun isNumber(text: String): Boolean = NUMBER.matches(input = text)

    private fun isString(text: String): Boolean {
        val raw = text.startsWith(prefix = "\"\"\"")
        val open =
            if (raw) {
                3
            } else {
                1
            }
        if (!text.startsWith(prefix = "\"") || text.length < 2 * open) {
            return false
        }
        if (stringEnd(text = text, start = 0) != text.length) {
            return false
        }
        val content = text.substring(startIndex = open, endIndex = text.length - open)
        return !hasTemplate(content = content, raw = raw)
    }

    private fun isChar(text: String): Boolean {
        if (!text.startsWith(prefix = "'")) {
            return false
        }
        return charEnd(text = text, start = 0) == text.length && text.length > 2
    }

    private fun isCall(text: String): Boolean {
        val match = CALL.matchEntire(input = text) ?: return false
        if (match.groupValues[1] !in CALLS) {
            return false
        }
        val arguments = match.groupValues[2]
        if (arguments.isBlank()) {
            return true
        }
        return splitArguments(text = arguments).all { argument -> isLiteralData(text = named(argument = argument)) }
    }

    private fun isTo(text: String): Boolean {
        val parts = topLevelSplits(text = text, separator = TO)
        if (parts.size == 1) {
            return false
        }
        return parts.all { part -> isLiteralData(text = part) }
    }

    /** [argument] without a named-argument prefix (`element = 1` becomes `1`). */
    private fun named(argument: String): String {
        val trimmed = argument.trim()
        val match = NAMED.matchEntire(input = trimmed) ?: return trimmed
        return match.groupValues[2]
    }

    /** The pieces of [text] between its top-level [separator] matches, strings and brackets respected. */
    private fun topLevelSplits(
        text: String,
        separator: Regex,
    ): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '"' -> i = stringEnd(text = text, start = i)

                '\'' -> i = charEnd(text = text, start = i)

                '(', '[', '{' -> {
                    depth += 1
                    i += 1
                }

                ')', ']', '}' -> {
                    depth -= 1
                    i += 1
                }

                else -> {
                    val match =
                        if (depth == 0) {
                            separator.matchAt(input = text, index = i)
                        } else {
                            null
                        }
                    if (match == null) {
                        i += 1
                    } else {
                        parts += text.substring(startIndex = start, endIndex = i)
                        start = i + match.value.length
                        i = start
                    }
                }
            }
        }
        parts += text.substring(startIndex = start)
        return parts
    }

    private fun splitArguments(text: String): List<String> {
        val parts = topLevelSplits(text = text, separator = COMMA)
        return if (parts.size > 1 && parts.last().isBlank()) {
            parts.dropLast(n = 1)
        } else {
            parts
        }
    }

    /** The index behind the string that starts at [start], or [text]'s length when the string is not closed. */
    private fun stringEnd(
        text: String,
        start: Int,
    ): Int {
        if (text.startsWith(prefix = "\"\"\"", startIndex = start)) {
            var i = start + 3
            while (i < text.length) {
                if (text.startsWith(prefix = "\"\"\"", startIndex = i)) {
                    i += 3
                    while (i < text.length && text[i] == '"') {
                        i += 1
                    }
                    return i
                }
                i += 1
            }
            return text.length
        }
        var i = start + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '"' -> return i + 1
                else -> i += 1
            }
        }
        return text.length
    }

    /** The index behind the character literal that starts at [start], or [text]'s length when it is not closed. */
    private fun charEnd(
        text: String,
        start: Int,
    ): Int {
        var i = start + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '\'' -> return i + 1
                else -> i += 1
            }
        }
        return text.length
    }

    /**
     * Whether [content] holds a string template: a `$` followed by a letter, `_`, a backtick or `{`. In a raw string
     * no character is escaped; in an ordinary string `\$` is not a template.
     */
    private fun hasTemplate(
        content: String,
        raw: Boolean,
    ): Boolean {
        var i = 0
        while (i < content.length) {
            when (content[i]) {
                '\\' -> {
                    if (raw) {
                        i += 1
                    } else {
                        i += 2
                    }
                }

                '$' -> {
                    if (startsTemplate(content = content, dollar = i)) {
                        return true
                    }
                    i += 1
                }

                else -> i += 1
            }
        }
        return false
    }

    private fun startsTemplate(
        content: String,
        dollar: Int,
    ): Boolean {
        val next = content.getOrNull(index = dollar + 1) ?: return false
        return next == '{' || next == '_' || next == '`' || next.isLetter()
    }
}
