package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CompanionVerdictTest {
    @Test
    fun `TS-03 K-13 a companion val of a third-party type fails without a verdict`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                import java.util.Date
                class Value {
                    companion object {
                        val now: Date = Date()
                        val client: OkHttpClient = OkHttpClient()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 property 'now' holds 'Date', not provably immutable",
                    "K-13 property 'client' holds 'OkHttpClient', not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 provably immutable types pass`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                import kotlin.time.Duration
                import kotlinx.collections.immutable.PersistentList
                import kotlinx.collections.immutable.persistentListOf

                enum class Mode { AUTO, MANUAL }

                object Limits { val max: Int = 4 }

                class Holder(val name: String)

                class Other {
                    companion object {
                        const val NAME: String = "other"
                        val threshold: Int = 3
                    }
                }

                class Value {
                    companion object {
                        val duration: Duration = Duration.ZERO
                        val pattern: Regex = Regex("x")
                        val mode: Mode = Mode.AUTO
                        val names: Map<String, List<Int>> = mapOf()
                        val persistent: PersistentList<String> = persistentListOf("a")
                        val limits: Limits = Limits
                        val holder: Holder = Holder("a")
                        val empty: List<Nothing> = emptyList()
                        val count: UInt = 4u
                        val otherName = Other.NAME
                        val otherThreshold = Other.threshold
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
    fun `TS-03 K-13 an unwritten type counts when its initializer shows an immutable type`(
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
                        val pattern = Regex("x")
                        val names = setOf("a", "b")
                        val text = "hello"
                        val count = 42
                        val flag = true
                        val numbers = listOf(1, 2, 3)
                        val wait = 300.milliseconds
                        val hex = 0xFF000000.toInt()
                        val bad = mutableListOf<Int>()
                        val worse = computeValue()
                    }
                }

                private fun computeValue(): Int = 1
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-13 property 'bad' holds an inferred type, not provably immutable",
                    "K-13 property 'worse' holds an inferred type, not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 references to enum entries, objects, members and sums of immutables pass`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                import kotlin.time.Duration

                enum class Token { OPEN, CLOSE }

                object Limits {
                    val max: Int = 4
                    const val MIN: Int = 1
                }

                class Value {
                    companion object {
                        const val DEFAULT = 7
                        val tokens = setOf(Token.OPEN, Token.CLOSE)
                        val byWord = mapOf("open" to Token.OPEN)
                        val all = tokens + setOf(Token.CLOSE)
                        val limit = Limits.max
                        val floor = Limits.MIN
                        val own = DEFAULT
                        val span: Duration = Duration.ZERO
                        val bad = Token.OPEN.ordinal + computeValue()
                    }
                }

                private fun computeValue(): Int = 1
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    element = "K-13 property 'bad' holds an inferred type, not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 a raw string ending in a quote and a recursive val-only tree pass`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Node(val children: Map<String, Node>)

                class BadNode(val children: Map<String, BadNode>, var count: Int)

                class Value {
                    companion object {
                        val pattern = Regex(${"\"\"\""}fill="([^"]+)${"\"\"\"\""})
                        val empty = Node(children = emptyMap())
                        val bad = BadNode(children = emptyMap(), count = 0)
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    element = "K-13 property 'bad' holds an inferred type, not provably immutable",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 an approved entry lets a file keep a third-party val`(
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
                        val client: OkHttpClient = OkHttpClient()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val offences = CompanionChecks.check(files = files)
        assertEquals(expected = 1, actual = offences.size)
        val known = verdictFor(offences = offences, why = "approved by A Person 2027-01-31")
        assertK13(files = files, known = known)
    }

    @Test
    fun `TS-03 K-13 an entry without a person's approval still fails`(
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
                        val client: OkHttpClient = OkHttpClient()
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val offences = CompanionChecks.check(files = files)
        assertEquals(expected = 1, actual = offences.size)
        val known = verdictFor(offences = offences, why = "old code, nobody asked")
        val failure = assertFailsWith<AssertionError> { assertK13(files = files, known = known) }
        assertTrue(
            actual = "approved by" in failure.message.orEmpty(),
            message = "failed for another reason: ${failure.message}",
        )
    }

    @Test
    fun `TS-03 K-13 a JvmStatic BeforeAll or AfterAll is exempt in a test source set`(
        @TempDir dir: File,
    ) {
        writeTestSourceFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                class Value {
                    companion object {
                        @JvmStatic @BeforeAll fun setUp() {}
                        @JvmStatic @AfterAll fun tearDown() {}
                    }
                }
                """.trimIndent(),
        )
        writeTestSourceFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Each.kt",
            content =
                """
                class Each {
                    companion object {
                        @JvmStatic @BeforeEach fun each() {}
                    }
                }
                """.trimIndent(),
        )
        writeTestSourceFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Plain.kt",
            content =
                """
                class Plain {
                    companion object {
                        @BeforeAll fun plain() {}
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "K-13 non-factory function each",
                    "K-13 non-factory function plain",
                ),
            actual = CompanionChecks.check(files = files).map { it.what }.sorted(),
        )
    }

    @Test
    fun `TS-03 K-13 a JvmStatic BeforeAll is not exempt outside a test source set`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Main.kt",
            content =
                """
                class Main {
                    companion object {
                        @JvmStatic @BeforeAll fun setUp() {}
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 non-factory function setUp"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-13 an override member of an implementing companion is exempt`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Value.kt",
            content =
                """
                interface Codec {
                    val descriptor: OkHttpClient
                    fun encode(): String
                }

                class Value {
                    companion object : Codec {
                        override val descriptor: OkHttpClient = OkHttpClient()
                        override fun encode(): String = ""
                        fun debug(): String = ""
                    }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-13 non-factory function debug"),
            actual = CompanionChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    /** A K-13 ledger that counts each offending file exactly, with the given reason. */
    private fun verdictFor(
        offences: List<Offence>,
        why: String,
    ): Map<String, Known> =
        mapOf(
            pair =
                "K-13" to
                    Known(
                        entries =
                            offences.groupBy { offence -> offence.path }.mapValues { (_, found) ->
                                Known.Entry(count = found.size, why = why)
                            },
                    ),
        )
}

/** Plants a file in the `commonTest` source set of a module of [root], which counts as a repository of its own. */
private fun writeTestSourceFixture(
    root: File,
    module: String,
    path: String,
    content: String,
) {
    val file = File(root, "$module/src/commonTest/kotlin/$path")
    file.parentFile.mkdirs()
    file.writeText(text = content)
    root.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.appendText(text = "")
}
