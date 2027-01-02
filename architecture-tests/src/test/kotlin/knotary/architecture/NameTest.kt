package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoParentDeclaration
import com.lemonappdev.konsist.api.provider.KoParentProvider
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Core: names that say nothing more than the number (K-07) and fakes that stand in for nothing (TS-06). */
internal object NameChecks {
    private val NUMBER_WORDS: Set<String> =
        setOf(
            "ZERO",
            "ONE",
            "TWO",
            "THREE",
            "FOUR",
            "FIVE",
            "SIX",
            "SEVEN",
            "EIGHT",
            "NINE",
            "TEN",
            "ELEVEN",
            "TWELVE",
            "HUNDRED",
            "THOUSAND",
            "HALF",
            "THIRD",
            "QUARTER",
            "THREE_QUARTERS",
            "DOUBLE",
            "TWICE",
        )
    private val FAKE: Regex = Regex(pattern = """^Fake(?:[A-Z\d_]|$)""")

    /** A property whose whole name, without `_F`, is a number word. */
    public fun numberWordConstants(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            file
                .properties(includeNested = true)
                .filter { property -> property.name.removeSuffix(suffix = "_F") in NUMBER_WORDS }
                .map { property ->
                    Offence(
                        path = ScopeHelpers.relPath(file = file),
                        what = "K-07 '${property.name}' only repeats its number at line ${lineOf(
                            location = property.location,
                        )}",
                    )
                }
        }

    /**
     * A class or object named `Fake*` that implements no interface, itself or through a class it extends. Only a class
     * in [files] is followed to its own supertypes, so that a library class counts the same on every classpath. A
     * class is found by its simple name, also when the supertype names it with its outer class (`Outer.Base()`).
     */
    public fun fakesWithoutInterface(files: List<KoFileDeclaration>): List<Offence> {
        val classes = files.flatMap { it.classes(includeNested = true, includeLocal = true) }.groupBy { it.name }
        return files.flatMap { file ->
            val types = file.classes(includeNested = true, includeLocal = true) + file.objects(includeNested = true)
            types
                .filter { type ->
                    FAKE.containsMatchIn(input = type.name) &&
                        !implementsAnInterface(type = type, classes = classes, seen = setOf(element = type.name))
                }.map { type ->
                    Offence(
                        path = ScopeHelpers.relPath(file = file),
                        what = "TS-06 '${type.name}' implements no interface",
                    )
                }
        }
    }

    private fun implementsAnInterface(
        type: KoParentProvider,
        classes: Map<String, List<KoClassDeclaration>>,
        seen: Set<String>,
    ): Boolean =
        type.parents().any { parent ->
            isInterface(parent = parent) ||
                classes[parent.name.substringAfterLast(delimiter = '.')].orEmpty().filter { it.name !in seen }.any {
                    implementsAnInterface(type = it, classes = classes, seen = seen + it.name)
                }
        }

    /** A supertype written without a constructor call is an interface, also one from outside the scanned code. */
    private fun isInterface(parent: KoParentDeclaration): Boolean =
        !parent.text
            .substringBefore(delimiter = " by ")
            .trimEnd()
            .endsWith(suffix = ")")

    /** Konsist's location is `path:line:column`. */
    private fun lineOf(location: String): String =
        location.substringBeforeLast(delimiter = ':').substringAfterLast(delimiter = ':')
}

class NameTest {
    private val allFiles: List<KoFileDeclaration> = ScopeHelpers.allProjectFiles() + ScopeHelpers.buildLogicFiles()

    @Test
    fun `K-07 no constant is named after its number`() {
        assertNone(
            rule = "K-07: A constant named with a number word only repeats the number",
            offences = NameChecks.numberWordConstants(files = allFiles),
            where = ".claude/rules/kotlin-style.md",
        )
    }

    @Test
    fun `TS-06 every fake implements an interface`() {
        assertNone(
            rule = "TS-06: A Fake* class or object implements the interface it stands in for",
            offences = NameChecks.fakesWithoutInterface(files = allFiles),
            where = ".claude/rules/tests.md",
        )
    }

    @Test
    fun `TS-03 K-07 catches a constant named with a number word`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = "Numbers.kt").writeText(
            text =
                """
                package planted

                const val TWO: Int = 2
                val HALF_F: Float = 0.5f

                object Turns {
                    const val THREE_QUARTERS: Double = 0.75
                    val COLUMNS: Int = 3
                    val ONE_DAY: Int = 1
                    val TWOS: Int = 2
                }

                fun area(width: Int): Int {
                    val half = width / 2
                    return half
                }
                """.trimIndent(),
        )
        val found =
            NameChecks.numberWordConstants(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
            )
        assertEquals(
            expected =
                listOf(
                    "K-07 'TWO' only repeats its number at line 3",
                    "K-07 'HALF_F' only repeats its number at line 4",
                    "K-07 'THREE_QUARTERS' only repeats its number at line 7",
                ),
            actual = found.map { offence -> offence.what },
        )
    }

    @Test
    fun `TS-03 TS-06 catches a fake that implements no interface`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = "Fakes.kt").writeText(
            text =
                """
                package planted

                import kotlin.time.TimeSource

                interface NotesPort

                abstract class BaseNotes : NotesPort

                class FakeNotes : NotesPort

                class FakeTime(private val source: TimeSource) : TimeSource by source

                class FakeIndirect : BaseNotes()

                class FakeClock : kotlin.time.TimeSource

                class FakeHandler : Handler<() -> Unit>

                class Faker

                class FakeData

                object FakeIds

                open class Note

                class FakeNote : Note()

                class FakeFailure : Exception()

                class Outer {
                    abstract class Base : NotesPort
                }

                class FakeNested : Outer.Base()
                """.trimIndent(),
        )
        val found =
            NameChecks.fakesWithoutInterface(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
            )
        assertEquals(
            expected =
                listOf(
                    "TS-06 'FakeData' implements no interface",
                    "TS-06 'FakeFailure' implements no interface",
                    "TS-06 'FakeIds' implements no interface",
                    "TS-06 'FakeNote' implements no interface",
                ),
            actual = found.map { offence -> offence.what }.sorted(),
        )
    }
}
