package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration

/** A declaration and its source file, indexed by fully qualified name for LP-08. */
internal data class TypeFacts(
    val name: String,
    val file: KoFileDeclaration,
    val declaration: KoClassAndInterfaceAndObjectDeclaration,
)

/** Source-level checks shared by LP-08's adapter scans. */
internal object DomainLogicText {
    /** Constructor-call syntax, retaining qualifiers across line breaks. */
    public val constructorCall: Regex =
        Regex(pattern = """(?<![\w@])((?:[A-Za-z_]\w*\s*\.\s*)*[A-Z]\w*)\s*(?:<[\w\s,.<>*?]+>)?\s*\(""")

    /** A constructor reference with an optional enclosing type. */
    public val constructorReference: Regex =
        Regex(pattern = """(?<![\w:])((?:[A-Za-z_]\w*\.)*[A-Z]\w*)?::\s*((?:[A-Za-z_]\w*\.)*[A-Z]\w*)""")

    /** Declaration syntax immediately preceding a name. */
    public val declarationBefore: Regex = Regex(pattern = """\b(?:class|interface|object|fun)\s+(?:<[^>]+>\s*)?$""")

    private val header: Regex = Regex(pattern = """(?m)^[ \t]*(?:package|import)\b.*$""")
    private val inbound: Set<Zone> = setOf(Zone.IN_FACADE, Zone.IN_PRESENTATION, Zone.IN_OTHER)
    private val clampCalls: Set<String> =
        setOf("take", "takeLast", "substring", "coerceIn", "coerceAtMost", "coerceAtLeast", "minOf", "maxOf")

    /** Source with comments, literal text and headers blanked, retaining template expressions and offsets. */
    public fun codeOf(file: KoFileDeclaration): String =
        header.replace(input = Blank.strip(source = file.text, keepTemplates = true)) { match ->
            " ".repeat(n = match.value.length)
        }

    /** Whether a non-test source belongs to an inbound adapter. */
    public fun isInbound(file: KoFileDeclaration): Boolean =
        !ScopeHelpers.isTestFile(file = file) && ScopeHelpers.classifyFile(file = file)?.zone in inbound

    /** Whether a non-test source belongs to a domain or core module. */
    public fun isDomainFile(file: KoFileDeclaration): Boolean {
        if (ScopeHelpers.isTestFile(file = file)) {
            return false
        }
        val info = ScopeHelpers.classifyFile(file = file) ?: return false
        return info.zone == Zone.DOMAIN || info.tier == Tier.CORE
    }

    /** True when a local immutable variable directly holds the referenced limit or its numeric conversion. */
    public fun isAlias(
        file: KoFileDeclaration,
        start: Int,
        end: Int,
    ): Boolean =
        file.functions(includeNested = true, includeLocal = true).flatMap { it.variables }.any { variable ->
            val text = variable.text
            val location = variable.location
            val line =
                location.substringBeforeLast(delimiter = ':').substringAfterLast(delimiter = ':').toIntOrNull()
                    ?: return@any false
            val column = location.substringAfterLast(delimiter = ':').toIntOrNull() ?: return@any false
            if (line < 1 || column < 1) {
                return@any false
            }
            val offset =
                file.text
                    .split('\n')
                    .take(n = line - 1)
                    .sumOf { it.length + 1 } + column - 1
            if (offset < 0 || !file.text.startsWith(prefix = text, startIndex = offset)) {
                return@any false
            }
            if (!variable.isVal || start < offset) {
                false
            } else if (end > offset + text.length) {
                false
            } else {
                val prefix = text.substring(startIndex = 0, endIndex = start - offset)
                val suffix = text.substring(startIndex = end - offset)
                Regex(pattern = """=\s*\(*\s*$""").containsMatchIn(input = prefix) &&
                    Regex(pattern = """^\s*(?:\)\s*)*(?:\.to(?:Float|Double|Int|Long)\(\))?\s*$""")
                        .matches(input = suffix)
            }
        }

    /** True when the reference is an argument of a recognised limit-applying call. */
    public fun isArgumentOfClamp(
        code: String,
        offset: Int,
    ): Boolean {
        var depth = 0
        var i = offset - 1
        while (i >= 0) {
            when (code[i]) {
                ')' -> {
                    depth += 1
                }

                '(' -> {
                    if (depth == 0) {
                        val name = nameBefore(code = code, open = i)
                        if (name in clampCalls) {
                            return true
                        }
                    } else {
                        depth -= 1
                    }
                }
            }
            i -= 1
        }
        return false
    }

    /** True when the call names a local function or a member rather than a constructor. */
    public fun isFunctionCall(
        file: KoFileDeclaration,
        code: String,
        match: MatchResult,
        files: List<KoFileDeclaration>,
        target: String,
    ): Boolean {
        val start = match.range.first
        if (start > 0 && code[start - 1] == '.') {
            return true
        }
        val word = match.groupValues[1]
        if ('.' in word) {
            return false
        }
        val end = code.indexOf(char = ')', startIndex = match.range.last + 1)
        if (end < 0) {
            return false
        }
        val args =
            Regex(pattern = """\b(\w+)\s*=""")
                .findAll(input = code.substring(startIndex = match.range.last + 1, endIndex = end))
                .map { it.groupValues[1] }
                .toSet()
        val argumentTypes = literalTypes(text = file.text.substring(startIndex = match.range.last + 1, endIndex = end))
        val constructorCouldMatch =
            constructorCouldMatch(files = files, target = target, args = args, types = argumentTypes)
        if (constructorCouldMatch) {
            return false
        }
        return files.filter { it.packagee?.name == file.packagee?.name }.any { source ->
            source.functions(includeNested = true, includeLocal = false).any { function ->
                isVisible(function = function, source = source, file = file, start = start) &&
                    function.name == word && args.isNotEmpty() &&
                    args.all { arg ->
                        function.parameters.any {
                            it.name == arg &&
                                compatibleLiteral(type = it.type.text, literalType = argumentTypes[arg])
                        }
                    } &&
                    function.parameters.all { it.name in args || it.defaultValue != null }
            }
        }
    }

    private fun isVisible(
        function: KoFunctionDeclaration,
        source: KoFileDeclaration,
        file: KoFileDeclaration,
        start: Int,
    ): Boolean {
        val owner = function.containingDeclaration as? KoClassAndInterfaceAndObjectDeclaration
        val ownerStart = file.text.lastIndexOf(string = owner?.text.orEmpty(), startIndex = start)
        val insideOwner = source == file && owner != null && ownerStart >= 0 && start < ownerStart + owner.text.length
        return (function.isTopLevel && (source == file || !function.hasPrivateModifier)) || insideOwner
    }

    private fun literalTypes(text: String): Map<String, String> =
        Regex(pattern = """\b(\w+)\s*=\s*("[^"]*"|-?\d+\b|true\b|false\b)""")
            .findAll(input = text)
            .associate { argument ->
                val value = argument.groupValues[2]
                argument.groupValues[1] to
                    when {
                        value.startsWith(prefix = "\"") -> "String"
                        value == "true" || value == "false" -> "Boolean"
                        else -> "Int"
                    }
            }

    private fun constructorCouldMatch(
        files: List<KoFileDeclaration>,
        target: String,
        args: Set<String>,
        types: Map<String, String>,
    ): Boolean =
        files.any { source ->
            source.classes(includeNested = true).any { declaration ->
                declaration.fullyQualifiedName == target &&
                    declaration.primaryConstructor?.parameters?.let { parameters ->
                        args.all { arg ->
                            parameters.any {
                                it.name == arg && compatibleLiteral(type = it.type.text, literalType = types[arg])
                            }
                        } && parameters.all { it.name in args || it.defaultValue != null }
                    } == true
            }
        }

    private fun compatibleLiteral(
        type: String,
        literalType: String?,
    ): Boolean =
        literalType == null || type.removeSuffix(suffix = "?") !in setOf("String", "Int", "Boolean") ||
            type.removeSuffix(suffix = "?") == literalType

    private fun nameBefore(
        code: String,
        open: Int,
    ): String {
        var nameEnd = open
        while (nameEnd > 0 && code[nameEnd - 1].isWhitespace()) {
            nameEnd -= 1
        }
        var nameStart = nameEnd
        while (nameStart > 0 && (code[nameStart - 1].isLetterOrDigit() || code[nameStart - 1] == '_')) {
            nameStart -= 1
        }
        return code.substring(startIndex = nameStart, endIndex = nameEnd)
    }
}
