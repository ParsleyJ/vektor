package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pack: kmp (KM-02). */
internal object RegexSafetyChecks {
    /** Reports nested quantified groups in literal commonMain Regex constructors. */
    fun check(files: List<KoFileDeclaration>): List<Offence> =
        files.filter { ScopeHelpers.sourceSet(file = it) == "commonMain" }.flatMap { file ->
            val source = file.text
            val aliases = file.imports.filter { it.name == "kotlin.text.Regex" }.mapNotNull { it.alias?.name }
            val shadowed =
                file.imports.any {
                    (it.alias?.name ?: it.name.substringAfterLast(delimiter = '.')) == "Regex" &&
                        it.name != "kotlin.text.Regex"
                }
            val names =
                (
                    if (shadowed) {
                        emptyList()
                    } else {
                        listOf(element = "Regex")
                    }
                ) + aliases
            val constructors =
                (listOf(element = """kotlin\.text\.Regex""") + names.map { Regex.escape(literal = it) })
                    .joinToString(separator = "|")
            val constructorsFound =
                Regex(pattern = """(?<![\w.])(?:$constructors)\s*\(""")
                    .findAll(input = Blank.strip(source = source))
                    .mapNotNull { call ->
                        val tail = source.substring(startIndex = call.range.last + 1)
                        val named =
                            Regex(pattern = """\bpattern\s*=\s*""")
                                .find(input = Blank.strip(source = tail).substringBefore(delimiter = ')'))
                        val argument =
                            if (named == null) {
                                tail
                            } else {
                                tail.substring(startIndex = named.range.first)
                            }
                        val problem = argumentProblem(source = argument)
                        problem?.let {
                            val detail =
                                if (it == "backtracking Regex") {
                                    "$it at line ${Blank.lineOf(source = source, offset = call.range.first)}"
                                } else {
                                    it
                                }
                            Offence(path = ScopeHelpers.relPath(file = file), what = detail)
                        }
                    }.toList()
            val conversions = conversions(file = file)
            val references =
                Regex(pattern = """::\s*(?:$constructors)\b""")
                    .findAll(input = Blank.strip(source = source))
                    .map {
                        Offence(path = ScopeHelpers.relPath(file = file), what = "make it a literal")
                    }.toList()
            constructorsFound + conversions + references
        }

    private fun conversions(file: KoFileDeclaration): List<Offence> {
        val source = file.text
        return Regex(pattern = """\.\s*toRegex\s*\(""")
            .findAll(input = Blank.strip(source = source))
            .mapNotNull { call ->
                val prefix = source.substring(startIndex = 0, endIndex = call.range.first).trimEnd()
                val literal =
                    Regex(pattern = "(\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\")$")
                        .find(input = prefix)
                        ?.value
                val problem =
                    if (literal == null) {
                        "make it a literal"
                    } else {
                        argumentProblem(source = "$literal)")
                    }
                problem?.let {
                    val detail =
                        if (it == "backtracking Regex") {
                            "$it at line ${Blank.lineOf(source = source, offset = call.range.first)}"
                        } else {
                            it
                        }
                    Offence(path = ScopeHelpers.relPath(file = file), what = detail)
                }
            }.toList()
    }

    private fun argumentProblem(source: String): String? {
        val argument =
            source
                .trimStart()
                .replaceFirst(regex = Regex(pattern = """^pattern\s*=\s*"""), replacement = "")
        val match = Regex(pattern = "^\"(?:\\\\.|[^\"\\\\])*\"").find(input = argument)
        val raw = argument.startsWith(prefix = "\"\"\"")
        val literal =
            if (raw) {
                argument.removePrefix(prefix = "\"\"\"").substringBefore(delimiter = "\"\"\"")
            } else {
                match?.value?.removeSurrounding(delimiter = "\"")
            }
        val end =
            if (raw) {
                (literal?.length ?: 0) + 6
            } else {
                match?.value?.length ?: 0
            }
        val constantLiteral = literal?.replace(oldValue = "\${'$'}", newValue = "$")
        if (constantLiteral == null) {
            return "make it a literal"
        }
        val interpolated =
            Regex(pattern = """\$(?:[A-Za-z_{`])""").findAll(input = constantLiteral).any { match ->
                raw || constantLiteral
                    .substring(startIndex = 0, endIndex = match.range.first)
                    .takeLastWhile { it == '\\' }
                    .length % 2 == 0
            }
        if (interpolated ||
            argument.drop(n = end).trimStart().firstOrNull() !in listOf(',', ')')
        ) {
            return "make it a literal"
        }
        val pattern =
            if (raw) {
                constantLiteral
            } else {
                constantLiteral.replace(oldValue = "\\\\", newValue = "\\")
            }
        return if (nestedQuantifier(pattern = pattern) || hasBackreference(pattern = pattern)) {
            "backtracking Regex"
        } else {
            null
        }
    }

    private fun nestedQuantifier(pattern: String): Boolean {
        val groups = mutableListOf<Boolean>()
        var escaped = false
        var characterClass = false
        pattern.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false

                char == '\\' -> escaped = true

                char == '[' -> characterClass = true

                char == ']' -> characterClass = false

                characterClass -> Unit

                char == '(' -> groups.add(element = false)

                char == ')' && groups.isNotEmpty() -> {
                    val contains = groups.removeAt(index = groups.lastIndex)
                    if (contains && quantifierAt(pattern = pattern, index = index + 1)) {
                        return true
                    }
                    if (contains && groups.isNotEmpty()) {
                        groups[groups.lastIndex] = true
                    }
                }

                groups.isNotEmpty() && quantifierAt(pattern = pattern, index = index) &&
                    pattern.getOrNull(index = index - 1) != '(' -> groups[groups.lastIndex] = true
            }
        }
        return false
    }

    private fun quantifierAt(
        pattern: String,
        index: Int,
    ): Boolean {
        val char = pattern.getOrNull(index = index)
        return char in listOf('*', '+') ||
            (
                char == '{' &&
                    Regex(pattern = """^\{\d+,\}""").containsMatchIn(input = pattern.substring(startIndex = index))
            )
    }

    private fun hasBackreference(pattern: String): Boolean {
        var escaped = false
        pattern.forEachIndexed { index, char ->
            if (escaped) {
                if (char in '1'..'9' || (char == 'k' && pattern.getOrNull(index = index + 1) == '<')) {
                    return true
                }
                escaped = false
            } else if (char == '\\') {
                escaped = true
            }
        }
        return false
    }
}

class RegexSafetyTest {
    @Test
    fun `KM-02 check names toRegex and constructor references`() {
        val text = locateRepoRoot().resolve(relative = ".claude/rules/pack-kmp.md").readText()
        val section = text.substringAfter(delimiter = "## KM-02").substringBefore(delimiter = "## FP-06")
        assertTrue(actual = "toRegex" in section && "constructor references" in section)
    }

    @Test
    fun `KM-02 reports location of pathological pattern`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nval bad = Regex(\"(a+)+\")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val offence = RegexSafetyChecks.check(files = files).single()
        assertTrue(actual = "line 2" in offence.what)
    }

    @Test
    fun `KM-02 accepts literal dollar templates and reordered named arguments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                "package planted\n" +
                    "val first = Regex(" + "\"\"\"" + "^\\d+\${'$'}" + "\"\"\"" + ")\n" +
                    "val second = Regex(option = RegexOption.IGNORE_CASE, pattern = \"a+\")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 ignores platform files and comments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\n// Regex(\"(a+)+\")",
        )
        val platform = dir.resolve(relative = "shared-notes/domain/src/desktopMain/kotlin/Pattern.kt")
        platform.parentFile.mkdirs()
        platform.writeText(text = "package planted\nval regex = Regex(\"(a+)+\")")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 rejects regex constructor references`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nfun built(patterns: List<String>) = patterns.map(::Regex)",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 checks toRegex calls`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |val bad = "(a+)+".toRegex()
                |fun built(input: String) = input.toRegex()
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 2, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 rejects interpolation following backslashes`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                "package planted\n" +
                    "val raw = Regex(" + "\"\"\"" + "\\${'$'}suffix" + "\"\"\"" + ")\n" +
                    "val escaped = Regex(\"\\\\${'$'}sep\")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "make it a literal",
                    "make it a literal",
                ),
            actual =
                RegexSafetyChecks.check(files = files).map {
                    it.what
                },
        )
    }

    @Test
    fun `KM-02 rejects named backreferences`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nval pattern = Regex(" + "\"\"\"" + "(?<q>.)\\k<q>" + "\"\"\"" + ")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 permits optional and fixed count groups`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Patterns.kt",
            content =
                """package planted
                |val decimal = Regex(""" + "\"\"\"" + """^\d+(\.\d+)?$""" + "\"\"\"" + """)
                |val date = Regex(""" + "\"\"\"" + """^\d{4}(-\d{2})?$""" + "\"\"\"" +
                    """)
                |val url = Regex("(https?://)?x")
                |val hex = Regex("^([0-9A-Fa-f]{2})+$")
                    """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `KM-02 commonMain patterns avoid pathological backtracking`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.any { ScopeHelpers.sourceSet(file = it) == "commonMain" })
        assertNone(
            rule = "KM-02: commonMain Regex patterns are literal and avoid pathological backtracking",
            offences = RegexSafetyChecks.check(files = files),
            where = ".claude/rules/pack-kmp.md",
        )
    }

    @Test
    fun `TS-03 KM-02 detects nested quantifiers and accepts a simple pattern`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Patterns.kt",
            content =
                """package planted
                |val bad = Regex("(a+)+")
                |val good = Regex("a+")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 asks for a literal when the pattern is built at runtime`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nfun pattern(input: String) = Regex(input)",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = "make it a literal", actual = RegexSafetyChecks.check(files = files).single().what)
    }

    @Test
    fun `TS-03 KM-02 detects a backreference`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |val pattern = Regex("(a)\\1")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 accepts named literal arguments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |val pattern = Regex(pattern = "a+")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 checks raw string patterns`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nval pattern = Regex(" + "\"\"\"" + "(a+)+" + "\"\"\"" + ")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 detects a quantified group inside a starred alternation`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |val pattern = Regex("((a+)|b)*")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 detects a constructor imported under an alias`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |import kotlin.text.Regex as Pattern
                |val pattern = Pattern("(a+)+")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 rejects concatenated patterns`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |fun pattern(suffix: String) = Regex("a" + suffix)
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = "make it a literal", actual = RegexSafetyChecks.check(files = files).single().what)
    }

    @Test
    fun `TS-03 KM-02 rejects interpolated patterns`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nfun pattern(x: String) = Regex(\"a${'$'}x\")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = "make it a literal", actual = RegexSafetyChecks.check(files = files).single().what)
    }

    @Test
    fun `TS-03 KM-02 ignores a different imported Regex`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |import other.Regex
                |val pattern = Regex("(a+)+")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 detects bounded nested quantifiers without flagging group syntax`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content =
                """package planted
                |val bad = Regex("(a{2,})+")
                |val good = Regex("(?:a)+")
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = RegexSafetyChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 KM-02 does not mistake an escaped backslash for a backreference`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Pattern.kt",
            content = "package planted\nval pattern = Regex(" + "\"\"\"" + "\\\\1" + "\"\"\"" + ")",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = RegexSafetyChecks.check(files = files).size)
    }
}
