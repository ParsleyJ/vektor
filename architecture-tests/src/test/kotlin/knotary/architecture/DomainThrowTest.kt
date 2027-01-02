package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal object DomainThrowChecks {
    /** Reports domain throw expressions other than programmer-precondition exceptions. */
    fun check(files: List<KoFileDeclaration>): List<Offence> {
        val declared =
            files
                .flatMap { it.classesAndInterfacesAndObjects(includeNested = true) }
                .mapNotNull { it.fullyQualifiedName }
                .toSet()
        return files.filter { ScopeHelpers.classifyFile(file = it)?.zone == Zone.DOMAIN }.flatMap { file ->
            val allowed =
                setOf(
                    "kotlin.IllegalArgumentException",
                    "kotlin.IllegalStateException",
                    "java.lang.IllegalArgumentException",
                    "java.lang.IllegalStateException",
                )
            val names = TypeNames(file = file, declared = declared)
            val code = Blank.strip(source = file.text)
            val throws =
                Regex(pattern = """\bthrow\s+(?:\(\s*)*([\w.]+)""")
                    .findAll(input = code)
                    .filterNot {
                        val name = it.groupValues[1]
                        val found = names.resolve(word = name)
                        val resolved =
                            if ('.' in found) {
                                found
                            } else {
                                "kotlin.$found"
                            }
                        cancellationRethrow(code = code, offset = it.range.first, name = name, names = names) ||
                            (
                                resolved in allowed &&
                                    file.text
                                        .substring(startIndex = it.range.last + 1)
                                        .trimStart()
                                        .startsWith(prefix = "(")
                            )
                    }.map { Offence(path = ScopeHelpers.relPath(file = file), what = "throws ${it.groupValues[1]}") }
                    .toList()
            val calls =
                Regex(pattern = """\b(getOrThrow|TODO)\s*\(""")
                    .findAll(input = code)
                    .map {
                        Offence(path = ScopeHelpers.relPath(file = file), what = "calls ${it.groupValues[1]}")
                    }.toList()
            throws + calls
        }
    }

    private fun cancellationRethrow(
        code: String,
        offset: Int,
        name: String,
        names: TypeNames,
    ): Boolean =
        Regex(pattern = """\bcatch\s*\(\s*(\w+)\s*:\s*([\w.]+)\s*\)\s*\{""")
            .findAll(input = code.substring(startIndex = 0, endIndex = offset))
            .any { catch ->
                val type = names.resolve(word = catch.groupValues[2])
                val validType =
                    type in setOf("CancellationException", "kotlin.coroutines.cancellation.CancellationException")
                val body = code.substring(startIndex = catch.range.last + 1, endIndex = offset)
                catch.groupValues[1] == name && validType && body.count { it == '{' } >= body.count { it == '}' }
            }
}

class DomainThrowTest {
    @Test
    fun `CT-01 check names calls left to review`() {
        val rules = locateRepoRoot().resolve(relative = ".claude/rules/kotlin-contracts.md").readText()
        val section = rules.substringAfter(delimiter = "### CT-01").substringBefore(delimiter = "### CT-02")
        assertTrue(actual = "calls to other functions" in section)
    }

    @Test
    fun `CT-01 flags getOrThrow in domain`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content = "package planted\nfun load(): Note = port.load().getOrThrow()\nfun missing(): Nothing = TODO()",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 2, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `CT-01 ignores adapter throws comments and strings`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content = "package planted\n// throw RuntimeException()\nval text = \"throw RuntimeException()\"",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Store.kt",
            content = "package planted\nfun fail(): Nothing = throw RuntimeException()",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `CT-01 allows cancellation exception rethrow`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                "package planted\nfun save() { try { port.save() } " +
                    "catch (e: CancellationException) { undo(); throw e } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `CT-01 domain throws only programmer precondition exceptions`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.any { ScopeHelpers.classifyFile(file = it)?.zone == Zone.DOMAIN })
        assertNone(
            rule = "CT-01: Domain throws only IllegalArgumentException or IllegalStateException",
            offences = DomainThrowChecks.check(files = files),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 CT-01 rejects other exceptions and allows programmer preconditions`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                """package planted
                |fun bad(): Nothing = throw RuntimeException()
                |fun good(): Nothing = throw IllegalArgumentException()
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-01 rejects rethrowing an untyped exception`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content = "package planted\nfun bad(error: Throwable): Nothing = throw error",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-01 accepts fully qualified and aliased preconditions`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                """package planted
                |import kotlin.IllegalArgumentException as BadArgument
                |fun first(): Nothing = throw BadArgument()
                |fun second(): Nothing = throw kotlin.IllegalStateException()
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-01 checks parenthesized throw expressions`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                """package planted
                |fun bad(): Nothing = throw (RuntimeException())
                |fun good(): Nothing = throw (IllegalStateException())
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainThrowChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-01 does not allow an unrelated exception with the same name`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                """package planted
                |class IllegalArgumentException : Exception()
                |fun bad(): Nothing = throw IllegalArgumentException()
                """.trimMargin(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainThrowChecks.check(files = files).size)
    }
}
