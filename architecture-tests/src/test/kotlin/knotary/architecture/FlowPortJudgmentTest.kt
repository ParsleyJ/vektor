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

internal object FlowPortJudgment {
    /** Finds outbound ports that expose the same value as both a stream and a one-shot read. */
    fun duplicateReads(files: List<KoFileDeclaration>): List<Offence> {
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
        return ports.filter { it.fullyQualifiedName in implemented }.mapNotNull { port ->
            val functions = port.functions(includeNested = false)
            val types = TypeNames(file = port.containingFile, declared = emptySet())
            val live =
                (
                    functions.mapNotNull { function ->
                        streamValue(type = function.returnType?.text.orEmpty(), names = types)
                    } +
                        port
                            .properties(includeNested = false)
                            .mapNotNull { property -> streamValue(type = property.type?.text.orEmpty(), names = types) }
                ).toSet()
            val once =
                functions
                    .filter { it.name.startsWith(prefix = "get") || it.name.startsWith(prefix = "find") }
                    .map { normalized(type = it.returnType?.text.orEmpty()) }
            if (live.intersect(other = once.toSet()).isEmpty()) {
                null
            } else {
                Offence(
                    path = ScopeHelpers.relPath(file = port.containingFile),
                    what = "CT-03 '${port.name}' has live and one-shot reads of the same type",
                )
            }
        }
    }

    private fun streamValue(
        type: String,
        names: TypeNames,
    ): String? {
        val match =
            Regex(pattern = """^([\w.]+)\s*<(.+)>$""")
                .matchEntire(input = type.trim())
                ?: return null
        val flow = names.resolve(word = match.groupValues[1])
        return if (flow in
            setOf(
                "kotlinx.coroutines.flow.Flow",
                "kotlinx.coroutines.flow.StateFlow",
                "kotlinx.coroutines.flow.SharedFlow",
            )
        ) {
            normalized(type = match.groupValues[2])
        } else {
            null
        }
    }

    private fun normalized(type: String): String = type.filterNot { it.isWhitespace() }.removeSuffix(suffix = "?")
}

class FlowPortJudgmentTest {
    @Test
    @Tag(TRIGGER)
    fun `CT-03 an outbound port with live and one-shot reads needs a verdict`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty(), message = "CT-03 scanned no files")
        assertNone(
            rule = "CT-03: live and one-shot reads of the same type need a verdict",
            offences = FlowPortJudgment.duplicateReads(files = files),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 CT-03 catches a Flow declared as a property beside a one-shot read`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Notes.kt",
            content =
                """
                package ports
                import kotlinx.coroutines.flow.Flow
                interface NotesPort {
                    val notes: Flow<List<Note>>
                    suspend fun getNotes(): List<Note>
                }
                interface CleanPort {
                    val notes: Flow<List<Note>>
                    suspend fun getOwners(): List<Owner>
                }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.NotesPort
                import ports.CleanPort
                class NotesStorage : NotesPort
                class CleanStorage : CleanPort
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = FlowPortJudgment.duplicateReads(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertTrue(actual = "NotesPort" in found.single().what, message = found.single().what)
    }

    @Test
    fun `TS-03 CT-03 catches matching live and one-shot reads`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "ports/Notes.kt",
            content =
                """
                package ports
                import kotlinx.coroutines.flow.Flow
                interface Notes {
                    fun observeNote(): Flow<Note?>
                    fun getNote(): Note?
                }
                interface Clean {
                    fun observeNote(): Flow<Note?>
                    fun getOwner(): Owner?
                }
                interface Unrelated {
                    fun observeNote(): fake.Flow<Note?>
                    fun getNote(): Note?
                }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-example/out-storage",
            path = "Storage.kt",
            content =
                """
                import ports.Notes
                import ports.Clean
                import ports.Unrelated
                class NotesStorage : Notes
                class CleanStorage : Clean
                class OtherStorage : Unrelated
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = FlowPortJudgment.duplicateReads(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertTrue(actual = "Notes" in found.single().what)
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "CT-03: verdict", offences = found, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        pair =
                            found.single().path to
                                Known.Entry(count = 1, why = "Notes keeps both reads, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "CT-03: verdict", offences = found, where = "rules")
    }
}
