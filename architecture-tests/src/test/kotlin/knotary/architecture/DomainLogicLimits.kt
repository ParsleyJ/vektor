package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoInterfaceDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration

/** LP-08 scan for adapter uses of domain limits. */
internal object DomainLogicLimits {
    private val adapters: Set<Zone> = ScopeHelpers.adapterZones
    private val limitName: Regex = Regex(pattern = """^(?:MAX|MIN)_\w+$""")
    private val limitReference: Regex =
        Regex(pattern = """(?<![\w@])((?:[A-Za-z_]\w*\.)*)((?:MAX|MIN)_\w+)\b""")
    private val inOperator: Regex = Regex(pattern = """(?:!in\b|\bin\b)""")
    private val comparisonPairs: Set<String> = setOf("<=", ">=", "==", "!=")

    /** Finds recognized comparisons, clamps and local aliases of domain limit constants in adapters. */
    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val constants = domainConstants(files = files)
        if (constants.isEmpty()) {
            return emptyList()
        }
        val scope = TypeScope(files = files)
        return files.filter { isAdapter(file = it) }.flatMap { file ->
            checkLimitsIn(file = file, constants = constants, scope = scope)
        }
    }

    private fun checkLimitsIn(
        file: KoFileDeclaration,
        constants: Set<String>,
        scope: TypeScope,
    ): List<Offence> {
        val code = codeOf(file = file)
        val path = ScopeHelpers.relPath(file = file)
        return limitReference
            .findAll(input = code)
            .mapNotNull { match ->
                val constant =
                    resolveConstant(
                        scope = scope,
                        file = file,
                        qualifier = match.groupValues[1],
                        name = match.groupValues[2],
                        constants = constants,
                    ) ?: return@mapNotNull null
                val start = match.range.first
                val end = match.range.last + 1
                if (!isLimitUse(file = file, code = code, start = start, end = end)) {
                    return@mapNotNull null
                }
                val line = Blank.lineOf(source = file.text, offset = start)
                Offence(
                    path = path,
                    what =
                        "LP-08 uses domain limit '$constant' at line $line: " +
                            "the domain should offer a function that applies the limit",
                )
            }.toList()
    }

    private fun domainConstants(files: List<KoFileDeclaration>): Set<String> =
        files
            .filter { isDomainFile(file = it) }
            .flatMap { file ->
                file.properties(includeNested = true).mapNotNull { property ->
                    val owner = ownerOf(property = property) ?: return@mapNotNull null
                    if (!property.isVal || !limitName.matches(input = property.name)) {
                        return@mapNotNull null
                    }
                    "$owner.${property.name}"
                }
            }.toSet()

    private fun ownerOf(property: KoPropertyDeclaration): String? {
        val owner =
            when (val container = property.containingDeclaration) {
                is KoClassDeclaration -> container.fullyQualifiedName

                is KoInterfaceDeclaration -> container.fullyQualifiedName

                is KoObjectDeclaration -> {
                    val name = container.fullyQualifiedName
                    if (container.hasCompanionModifier) {
                        name?.substringBeforeLast(delimiter = '.')
                    } else {
                        name
                    }
                }

                else -> null
            } ?: return null
        return owner
    }

    private fun resolveConstant(
        scope: TypeScope,
        file: KoFileDeclaration,
        qualifier: String,
        name: String,
        constants: Set<String>,
    ): String? =
        scope
            .candidates(word = qualifier + name, file = file)
            .map { it.replace(oldValue = ".Companion.", newValue = ".") }
            .firstOrNull { it in constants }

    private fun isLimitUse(
        file: KoFileDeclaration,
        code: String,
        start: Int,
        end: Int,
    ): Boolean =
        DomainLogicText.isAlias(file = file, start = start, end = end) ||
            comparesAt(code = code, start = start, end = end) ||
            isWhenBranch(code = code, start = start, end = end) ||
            DomainLogicText.isArgumentOfClamp(code = code, offset = start)

    private fun isWhenBranch(
        code: String,
        start: Int,
        end: Int,
    ): Boolean {
        if (!Regex(pattern = """^\s*->""").containsMatchIn(input = code.substring(startIndex = end))) {
            return false
        }
        var depth = 0
        for (index in start - 1 downTo 0) {
            when (code[index]) {
                '}' -> depth += 1

                '{' -> {
                    if (depth == 0) {
                        val before = code.substring(startIndex = 0, endIndex = index)
                        return Regex(pattern = """\bwhen\s*\([^)]*\)\s*$""").containsMatchIn(input = before)
                    }
                    depth -= 1
                }
            }
        }
        return false
    }

    private fun comparesAt(
        code: String,
        start: Int,
        end: Int,
    ): Boolean =
        isComparisonAfter(code = code, end = end) ||
            isComparisonBefore(code = code, start = start) ||
            isRangeInComparison(code = code, start = start, end = end)

    private fun isComparisonAfter(
        code: String,
        end: Int,
    ): Boolean {
        val expression = code.substring(startIndex = end).substringBefore(delimiter = '\n')
        if (Regex(pattern = """^\s*(?:\.to(?:Float|Double|Int|Long)\(\)|[-+*/]\s*\d+)\s*(?:<=|>=|==|!=|<|>)""")
                .containsMatchIn(input = expression)
        ) {
            return true
        }
        var i = end
        while (i < code.length && code[i].isWhitespace()) {
            i += 1
        }
        if (i >= code.length) {
            return false
        }
        if (comparisonPairs.any { pair -> code.startsWith(prefix = pair, startIndex = i) }) {
            return true
        }
        if (code[i] == '<' || code[i] == '>') {
            return true
        }
        return inOperator.matchAt(input = code, index = i) != null
    }

    private fun isComparisonBefore(
        code: String,
        start: Int,
    ): Boolean {
        var i = start - 1
        while (i >= 0 && code[i].isWhitespace()) {
            i -= 1
        }
        if (i < 0) {
            return false
        }
        val prefix = code.substring(startIndex = lineStartOf(code = code, offset = start), endIndex = start)
        if (Regex(pattern = """\bin\s+[^)]*\buntil\s*$""").containsMatchIn(input = prefix) &&
            !Regex(pattern = """\bfor\s*\(""").containsMatchIn(input = prefix)
        ) {
            return true
        }
        if (code[i] == '<' && i >= 2 && code.substring(startIndex = i - 2, endIndex = i) == "..") {
            return false
        }
        if (i >= 1 && code.substring(startIndex = i - 1, endIndex = i + 1) in comparisonPairs) {
            return true
        }
        val loop = Regex(pattern = """\bfor\s*\([^)]*\bin\s*$""").containsMatchIn(input = prefix)
        return isAngleBefore(code = code, index = i) || (isInBefore(code = code, index = i) && !loop)
    }

    private fun isAngleBefore(
        code: String,
        index: Int,
    ): Boolean =
        when (code[index]) {
            '<' -> {
                true
            }

            '>' -> {
                index < 1 || code[index - 1] != '-'
            }

            else -> {
                false
            }
        }

    private fun isInBefore(
        code: String,
        index: Int,
    ): Boolean {
        val first = index - 1
        if (first < 0 || code[index] != 'n' || code[first] != 'i') {
            return false
        }
        val before =
            when {
                first >= 1 -> {
                    code[first - 1]
                }

                else -> {
                    ' '
                }
            }
        return !before.isLetterOrDigit() && before != '_'
    }

    private fun isRangeInComparison(
        code: String,
        start: Int,
        end: Int,
    ): Boolean {
        val before = start - 1
        val after = end
        val isLowerRangeBound =
            after + 1 < code.length && code[after] == '.' && code[after + 1] == '.'
        val isUpperRangeBound =
            (before >= 1 && code[before] == '.' && code[before - 1] == '.') ||
                (before >= 2 && code[before] == '<' && code[before - 1] == '.' && code[before - 2] == '.')
        if (!isLowerRangeBound && !isUpperRangeBound) {
            return false
        }
        val lineStart = lineStartOf(code = code, offset = start)
        val prefix = code.substring(startIndex = lineStart, endIndex = start)
        val withoutLoops =
            prefix.replace(regex = Regex(pattern = """\bfor\s*\(\s*(?:\([^)]*\)|\w+)\s+in\b"""), replacement = "")
        return inOperator.containsMatchIn(input = withoutLoops)
    }

    private fun lineStartOf(
        code: String,
        offset: Int,
    ): Int =
        when {
            offset == 0 -> {
                0
            }

            else -> {
                code.lastIndexOf(char = '\n', startIndex = offset - 1) + 1
            }
        }

    private fun codeOf(file: KoFileDeclaration): String = DomainLogicText.codeOf(file = file)

    private fun isAdapter(file: KoFileDeclaration): Boolean =
        !ScopeHelpers.isTestFile(file = file) && ScopeHelpers.classifyFile(file = file)?.zone in adapters

    private fun isDomainFile(file: KoFileDeclaration): Boolean = DomainLogicText.isDomainFile(file = file)
}
