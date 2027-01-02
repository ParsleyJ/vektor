package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.TRIGGER
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal object ThreadingPortJudgment {
    /** Finds asynchronous outbound ports without both documented threading and a contract test. */
    fun missingProof(files: List<KoFileDeclaration>): List<Offence> {
        val main = files.filterNot { ScopeHelpers.isTestFile(file = it) }
        val ports =
            main
                .filter { ScopeHelpers.classifyFile(file = it)?.zone == Zone.DOMAIN }
                .flatMap { it.interfaces(includeNested = true) }
        val names = ports.mapNotNull { it.fullyQualifiedName }.toSet()
        val implemented =
            main
                .filter { ScopeHelpers.classifyFile(file = it)?.zone == Zone.OUTBOUND }
                .flatMap { file ->
                    val types = TypeNames(file = file, declared = names)
                    file
                        .classesAndObjects(includeNested = true)
                        .flatMap { cls ->
                            cls.parents().map { types.resolve(word = it.name.substringBefore(delimiter = '<')) }
                        }
                }.toSet()
        return ports
            .filter { it.fullyQualifiedName in implemented }
            .filter { port ->
                val source = Blank.strip(source = port.text)
                Regex(
                    pattern =
                        """\b(?:Flow|StateFlow|SharedFlow|[Cc]allback|[Ll]istener)\b""" +
                            """|\b\w*(?:Callback|Listener)\b""" +
                            """|:\s*\([^)]*\)\s*->""",
                ).containsMatchIn(input = source)
            }.filter { port ->
                !documented(file = port.containingFile, name = port.name) ||
                    !hasContract(files = files, port = port.fullyQualifiedName.orEmpty(), file = port.containingFile)
            }.map { port ->
                Offence(
                    path = ScopeHelpers.relPath(file = port.containingFile),
                    what = "TS-07 '${port.name}' needs threading documentation and a contract test",
                )
            }
    }

    private fun documented(
        file: KoFileDeclaration,
        name: String,
    ): Boolean {
        val declaration = Regex.escape(literal = name)
        val kdoc =
            Regex(
                pattern =
                    """(?s)/\*\*((?:(?!\*/).)*)\*/\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:public\s+)?(?:fun\s+)?interface\s+$declaration\b""",
            ).find(input = file.text)
        return kdoc
            ?.groupValues
            ?.get(index = 1)
            ?.lines()
            ?.any { "Threading:" in it } == true
    }

    private fun hasContract(
        files: List<KoFileDeclaration>,
        port: String,
        file: KoFileDeclaration,
    ): Boolean {
        val module = ScopeHelpers.classifyFile(file = file)?.supermodule
        val simple = port.substringAfterLast(delimiter = '.')
        return files
            .filter { ScopeHelpers.isTestFile(file = it) }
            .filter { ScopeHelpers.classifyFile(file = it)?.supermodule == module }
            .filter { it.name.endsWith(suffix = "ContractTest") }
            .any { test ->
                val names = TypeNames(file = test, declared = setOf(element = port))
                names.resolve(word = simple) == port &&
                    Regex(pattern = """\b${Regex.escape(literal = simple)}\b""")
                        .containsMatchIn(input = Blank.strip(source = test.text))
            }
    }
}

class ThreadingPortJudgmentTest {
    @Test
    @Tag(TRIGGER)
    fun `TS-07 a port that calls back or emits needs threading documentation and a contract test`() {
        val files = ScopeHelpers.allProjectFiles()
        assertTrue(actual = files.isNotEmpty(), message = "TS-07 scanned no files")
        assertNone(
            rule =
                "TS-07: a port with a Flow, callback or listener member needs a Threading: KDoc line and a contract test",
            offences = ThreadingPortJudgment.missingProof(files = files),
            where = ".claude/rules/tests.md",
        )
    }

    @Test
    fun `TS-03 TS-07 sees a function-typed parameter and a Callback or Listener type`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Ports.kt",
            content =
                """
                package ports
                interface Watching { fun watch(onChange: (Note) -> Unit) }
                interface Saving { fun save(cb: SaveCallback) }
                interface Adding { fun add(l: NoteListener) }
                interface Plain { fun load(): String }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.Watching
                import ports.Saving
                import ports.Adding
                import ports.Plain
                class WatchingStorage : Watching
                class SavingStorage : Saving
                class AddingStorage : Adding
                class PlainStorage : Plain
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ThreadingPortJudgment.missingProof(files = files)
        val names =
            found
                .map { offence ->
                    offence.what.substringAfter(delimiter = '\'').substringBefore(delimiter = '\'')
                }.toSet()
        assertEquals(expected = setOf("Watching", "Saving", "Adding"), actual = names)
    }

    @Test
    fun `TS-03 TS-07 reads the Threading line of an annotated fun interface`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Ports.kt",
            content =
                """
                package ports
                import kotlinx.coroutines.flow.Flow
                /** Threading: emissions arrive in the collector's context. */
                public fun interface Documented { fun observe(): Flow<String> }
                /** Threading: calls arrive on the caller's thread. */
                @Deprecated("old")
                public interface Annotated { fun observe(): Flow<String> }
                public fun interface Undocumented { fun observe(): Flow<String> }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.Documented
                import ports.Annotated
                import ports.Undocumented
                class DocumentedStorage : Documented
                class AnnotatedStorage : Annotated
                class UndocumentedStorage : Undocumented
                """.trimIndent(),
        )
        val contract =
            dir.resolve(relative = "feature-example/out-storage/src/commonTest/kotlin/AllContractTest.kt")
        contract.parentFile.mkdirs()
        contract.writeText(
            text =
                "import ports.Documented\nimport ports.Annotated\nimport ports.Undocumented\n" +
                    "class AllContractTest { val a: Documented? = null; val b: Annotated? = null; val c: Undocumented? = null }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ThreadingPortJudgment.missingProof(files = files)
        val names =
            found
                .map { offence ->
                    offence.what.substringAfter(delimiter = '\'').substringBefore(delimiter = '\'')
                }.toSet()
        assertEquals(expected = setOf(element = "Undocumented"), actual = names)
    }

    @Test
    fun `TS-03 TS-07 needs threading documentation and a contract test`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Ports.kt",
            content =
                """
                package ports
                import kotlinx.coroutines.flow.Flow
                interface Missing { fun observe(): Flow<String> }
                /** Threading: emissions are delivered in the collector's context. */
                interface Covered { fun observe(): Flow<String> }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.Missing
                import ports.Covered
                class MissingStorage : Missing
                class CoveredStorage : Covered
                """.trimIndent(),
        )
        val test = dir.resolve(relative = "feature-example/out-storage/src/commonTest/kotlin/CoveredContractTest.kt")
        test.parentFile.mkdirs()
        test.writeText(text = "import ports.Covered\nclass CoveredContractTest { val port: Covered? = null }")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ThreadingPortJudgment.missingProof(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertTrue(actual = "Missing" in found.single().what)
    }

    @Test
    fun `TS-03 TS-07 a verdict clears the finding and the proof needs both parts`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Ports.kt",
            content =
                """
                package ports
                import kotlinx.coroutines.flow.Flow
                /** Threading: emissions arrive in the collector's context. */
                interface KDocOnly { fun observe(): Flow<String> }
                interface ContractOnly { fun observe(): Flow<String> }
                interface Listens { fun subscribe(listener: (String) -> Unit) }
                interface Plain { fun load(): String }
                interface Lonely { fun observe(): Flow<String> }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.KDocOnly
                import ports.ContractOnly
                import ports.Listens
                import ports.Plain
                class KDocOnlyStorage : KDocOnly
                class ContractOnlyStorage : ContractOnly
                class ListensStorage : Listens
                class PlainStorage : Plain
                """.trimIndent(),
        )
        val test =
            dir.resolve(relative = "feature-example/out-storage/src/commonTest/kotlin/ContractOnlyContractTest.kt")
        test.parentFile.mkdirs()
        test.writeText(
            text = "import ports.ContractOnly\nclass ContractOnlyContractTest { val port: ContractOnly? = null }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ThreadingPortJudgment.missingProof(files = files)
        val whats = found.map { it.what }
        assertEquals(expected = 3, actual = found.size)
        assertTrue(actual = whats.any { "KDocOnly" in it }, message = "a Threading: line alone must not clear")
        assertTrue(actual = whats.any { "ContractOnly" in it }, message = "a contract test alone must not clear")
        assertTrue(actual = whats.any { "Listens" in it }, message = "a callback member must fire")
        assertTrue(actual = whats.none { "Plain" in it || "Lonely" in it }, message = "clean ports must not fire")
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "TS-07: verdict", offences = found, where = "rules")
        }
        val why = "KDocOnly ContractOnly Listens, approved by Test 2026-12-30"
        val ledger =
            Known(entries = mapOf(pair = found.first().path to Known.Entry(count = 3, why = why)))
        ledger.assertNone(rule = "TS-07: verdict", offences = found, where = "rules")
    }
}
