package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompanionTest {
    @Test
    fun `K-13 companions contain immutable values and factories`() {
        assertK13(
            files = ScopeHelpers.allProjectFiles() + ScopeHelpers.buildLogicFiles(),
            known = KnownEntries.byRule,
        )
    }

    @Test
    fun `TS-03 K-13 companion functions are factories and properties are not var`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        const val LIMIT = 4
                        val name: String = "value"
                        var count = 0
                        fun fromText(text: String): Value = Value()
                        fun fromJson(text: String): Value = Value()
                        fun parse(text: String): Value = Value()
                        fun create(): Value = Value()
                        fun createOrNull(): Value = Value()
                        fun of(): Value = Value()
                        fun ofValue(): Value = Value()
                        fun debug(): String = "debug"
                        fun offset(): Int = 0
                        fun offer(x: Int): Int = x
                        fun parser(): Int = 0
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 var property 'count'",
                    "K-13 non-factory function debug",
                    "K-13 non-factory function offset",
                    "K-13 non-factory function offer",
                    "K-13 non-factory function parser",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 a companion val cannot hold mutable collections`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        val good: List<String> = listOf("x")
                        val bad: MutableList<String> = mutableListOf()
                        val alsoBad = mutableListOf<String>()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 property 'bad' holds 'MutableList<String>', not provably immutable",
                    "K-13 property 'alsoBad' holds an inferred type, not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 a companion val cannot hold a mutable class`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class MutableThing { var size = 0 }
                class ImmutableThing(val size: Int)
                class Value {
                    companion object {
                        val good: ImmutableThing = ImmutableThing(0)
                        val bad: MutableThing = MutableThing()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 property 'bad' holds 'MutableThing', not provably immutable"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 companions have no nested types or initialization blocks`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        class Nested
                        init { println("not a factory") }
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf("K-13 nested declaration Nested", "K-13 initialization block"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 a companion getter cannot expose a mutable type`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        val bad: MutableList<String> get() = mutableListOf()
                        val good: List<String> get() = listOf()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 property 'bad' holds 'MutableList<String>', not provably immutable"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 arrays are mutable values`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        val bad: ByteArray = byteArrayOf(1)
                        val alsoBad = arrayOf(1)
                        val good = listOf(1)
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 property 'bad' holds 'ByteArray', not provably immutable",
                    "K-13 property 'alsoBad' holds an inferred type, not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 resolves an imported mutable type alias`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                import kotlin.collections.MutableList as WorkingList
                class Value {
                    companion object {
                        val bad: WorkingList<String> = mutableListOf()
                        val good: List<String> = listOf()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 property 'bad' holds 'WorkingList<String>', not provably immutable"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 resolves a declared mutable type alias`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                typealias Working = MutableList<String>
                class Value {
                    companion object {
                        val bad: Working = mutableListOf()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 property 'bad' holds 'Working', not provably immutable"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 a clean companion passes`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class ImmutableThing(val size: Int)
                class Value {
                    companion object {
                        const val LIMIT = 4
                        val name: String = "value"
                        val things: List<ImmutableThing> = listOf(ImmutableThing(0))
                        val thing: ImmutableThing = ImmutableThing(1)
                        fun fromText(text: String): Value = Value()
                        fun parse(text: String): Value = Value()
                        fun of(): Value = Value()
                        fun create(): Value = Value()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = emptySet<String>(),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 comments and strings are not offences`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        // var count = 0
                        /* fun debug(): String = "debug" */
                        val text = "var count = 0; fun debug(); mutableListOf()"
                        const val LIMIT = 4
                        fun create(): Value = Value()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = emptySet<String>(),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 qualified names still resolve mutable types`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        val bad: MutableList<String> = mutableListOf()
                        val alsoBad: kotlin.collections.MutableSet<String> = mutableSetOf()
                        val good: List<String> = listOf()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 property 'bad' holds 'MutableList<String>', not provably immutable",
                    "K-13 property 'alsoBad' holds 'kotlin.collections.MutableSet<String>', not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }
}

/** The K-13 assertion on real or planted code: exact counts per file, and every entry approved by a person. */
internal fun assertK13(
    files: List<KoFileDeclaration>,
    known: Map<String, Known>,
) {
    val rule = "K-13: Companions contain immutable values and factories"
    ledgerFor(rule = rule, known = known)
        .assertNone(
            rule = rule,
            offences = CompanionChecks.check(files = files),
            where = ".claude/rules/kotlin-style.md",
        )
    val unapproved =
        known["K-13"]?.entries.orEmpty().filterNot { (_, entry) ->
            CompanionChecks.approved.matches(input = entry.why)
        }
    assertTrue(
        actual = unapproved.isEmpty(),
        message = "K-13: every entry's reason starts 'approved by <name> <date>': $unapproved",
    )
}
