package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Core (LP-08): an adapter never compares or clamps with a domain limit itself. */
class DomainLogicLimitsTest {
    @Test
    fun `LP-08 sees a multiline when branch comparing a limit`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/When.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun display(v: Int) = when (v) {
                    Layer.MAX_BORDERS -> 1
                    else -> 0
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees range membership nested in a loop iterable`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/NestedLoop.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun display(xs: List<Int>) {
                    for (x in xs.filter { it in 0..Layer.MAX_BORDERS }) show(x)
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees identical local aliases in different functions`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Repeated.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun first() { val cap = Layer.MAX_BORDERS }
                fun second() { val cap = Layer.MAX_BORDERS }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 2, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 does not treat a loop's lower limit as a comparison`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/LowerLoop.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun display() { for (slot in Layer.MIN_BORDERS..Layer.MAX_BORDERS) show(slot) }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = DomainLogicChecks.checkLimits(files = files))
    }

    @Test
    fun `LP-08 follows an adapter alias to a domain limit`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Alias.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                private typealias Limit = Layer
                fun display(name: String) = name.take(Limit.MAX_BORDERS)
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees a named companion import in androidMain`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        val source =
            File(
                dir,
                "shared-notes/in-presentation/src/androidMain/kotlin/knotary/shared/notes/inbound/presentation/Android.kt",
            )
        source.parentFile.mkdirs()
        source.writeText(
            text =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer.Companion.MAX_BORDERS
                fun compare(size: Int) = size < MAX_BORDERS
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees comparison forms involving limits`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Comparisons.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun checks(v: Int) {
                    val a = Layer.MAX_BORDERS.toFloat() < v
                    val b = Layer.MAX_BORDERS - 1 < v
                    val c = v in 0 until Layer.MAX_BORDERS
                    when (v) { Layer.MAX_BORDERS -> 1; else -> 0 }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 4, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees substring and takeLast clamps`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Cuts.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun cuts(name: String) {
                    name.substring(0, Layer.MAX_BORDERS)
                    name.takeLast(Layer.MAX_BORDERS)
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 2, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 sees local aliases but not displayed member values`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Aliases.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                data class UiState(val max: Int = Layer.MAX_BORDERS)
                class Screen { val max: Int = Layer.MAX_BORDERS }
                fun display() {
                    val cap =
                        Layer.MAX_BORDERS
                    val slider = Layer.MAX_BORDERS.toFloat()
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkLimits(files = files)
        assertEquals(
            expected = listOf(7, 8),
            actual =
                found.map {
                    it.what
                        .substringAfter(delimiter = "line ")
                        .substringBefore(delimiter = ":")
                        .toInt()
                },
        )
    }

    @Test
    fun `LP-08 sees limits in a named companion`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Named.kt",
            content =
                """
                package knotary.shared.notes.domain
                class Named { companion object Limits { const val MAX_M = 5 } }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/NamedUi.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Named
                fun compare(v: Int) = v < Named.MAX_M
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = DomainLogicChecks.checkLimits(files = files).size)
    }

    @Test
    fun `LP-08 distinguishes displayed ranges and loops from range comparisons`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Ranges.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun display(xs: List<Int>) {
                    show(Layer.MIN_BORDERS..<Layer.MAX_BORDERS)
                    for (slot in 0..Layer.MAX_BORDERS) show(slot)
                    for (x in xs) show(Layer.MIN_BORDERS..Layer.MAX_BORDERS)
                }
                fun compare(size: Int) = size in 0..<Layer.MAX_BORDERS
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkLimits(files = files)
        assertEquals(
            expected = listOf(element = 8),
            actual =
                found.map {
                    it.what
                        .substringAfter(delimiter = "line ")
                        .substringBefore(delimiter = ":")
                        .toInt()
                },
        )
    }

    @Test
    fun `LP-08 sees limits applied inside string templates`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/Template.kt",
            content =
                """
                package knotary.shared.notes.inbound.presentation
                import knotary.shared.notes.domain.Layer
                fun label(name: String): String = "${'$'}{name.take(Layer.MAX_BORDERS)}..."
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkLimits(files = files)

        assertEquals(expected = 1, actual = found.size)
    }

    @Test
    fun `LP-08 limits flags comparisons, clamps, aliases and core constants`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        plantLimitAdapters(dir = dir)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkLimits(files = files)

        assertEquals(
            expected = expectedLimitMessages,
            actual =
                found.map { offence ->
                    "${offence.path.substringAfter(delimiter = "${dir.name}/")}: ${offence.what}"
                },
        )
    }

    @Test
    fun `LP-08 limits ignores non-domain constants, plain ranges and displayed values`(
        @TempDir dir: File,
    ) {
        plantLimitDomains(dir = dir)
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "knotary/shared/notes/outbound/data/StorageLimits.kt",
            content = STORAGE_LIMITS,
        )
        writeFixture(
            root = dir,
            module = "shared-notes/in-presentation",
            path = "knotary/shared/notes/inbound/presentation/InDisplay.kt",
            content = IN_DISPLAY,
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = DomainLogicChecks.checkLimits(files = files)

        assertEquals(expected = emptyList(), actual = found.map { "${it.path}: ${it.what}" })
    }
}

private const val LAYER = "knotary.shared.notes.domain.Layer"
private const val NOTE_LIMITS = "knotary.core.id.NoteLimits"
private const val IN_PRESENTATION =
    "shared-notes/in-presentation/src/commonMain/kotlin/knotary/shared/notes/inbound/presentation/"
private const val OUT_DATA = "shared-notes/out-data/src/commonMain/kotlin/knotary/shared/notes/outbound/data/"

private val LAYER_DOMAIN =
    """
    package knotary.shared.notes.domain

    public class Layer {
        public companion object {
            public const val MAX_BORDERS: Int = 3
            public const val MIN_BORDERS: Int = 1
        }
    }
    """.trimIndent()

private val NOTE_LIMITS_DOMAIN =
    """
    package knotary.core.id

    public object NoteLimits {
        public const val MAX_LENGTH: Int = 64
        public const val MIN_LENGTH: Int = 4
    }
    """.trimIndent()

private val STORAGE_LIMITS =
    """
    package knotary.shared.notes.outbound.data

    public object StorageLimits {
        public const val MAX_BYTES: Int = 8
    }
    """.trimIndent()

private val IN_LIMITS =
    """
    package knotary.shared.notes.inbound.presentation

    import knotary.core.id.NoteLimits
    import knotary.shared.notes.domain.Layer

    public fun limits(size: Int, name: String): Int {
        val taken = name.take(Layer.MAX_BORDERS)
        val compared = if (size < Layer.MAX_BORDERS) size else 0
        val equal = if (size == Layer.MIN_BORDERS) 1 else 0
        val cap = Layer.MAX_BORDERS
        val bounded = size.coerceIn(Layer.MIN_BORDERS, Layer.MAX_BORDERS)
        val core = name.take(NoteLimits.MAX_LENGTH)
        val least = minOf(size, NoteLimits.MIN_LENGTH)
        val most = maxOf(size, Layer.MAX_BORDERS)
        val atMost = size.coerceAtMost(Layer.MAX_BORDERS)
        val atLeast = size.coerceAtLeast(Layer.MIN_BORDERS)
        return taken + compared + equal + cap + bounded + core + least + most + atMost + atLeast
    }
    """.trimIndent()

private val IN_OPERATORS =
    """
    package knotary.shared.notes.inbound.presentation

    import knotary.shared.notes.domain.Layer

    public fun compare(size: Int): Boolean =
        size > Layer.MAX_BORDERS ||
            size <= Layer.MAX_BORDERS ||
            size >= Layer.MIN_BORDERS ||
            size != Layer.MAX_BORDERS ||
            size in Layer.MIN_BORDERS..Layer.MAX_BORDERS
    """.trimIndent()

private val OUT_LIMITS =
    """
    package knotary.shared.notes.outbound.data

    import knotary.shared.notes.domain.Layer

    public fun clamp(size: Int): Int = size.coerceAtMost(Layer.MAX_BORDERS)
    """.trimIndent()

private val IN_DISPLAY =
    """
    package knotary.shared.notes.inbound.presentation

    import knotary.shared.notes.domain.Layer
    import knotary.shared.notes.outbound.data.StorageLimits

    private const val MAX_LOCAL: Int = 4

    public fun local(size: Int, name: String): Int {
        val taken = name.take(MAX_LOCAL)
        val compared = if (size < MAX_LOCAL) size else 0
        val storage = if (size < StorageLimits.MAX_BYTES) size else 0
        return taken + compared + storage
    }

    public fun display(): String = Layer.MAX_BORDERS.toString()

    public fun render(show: (Int) -> Unit) {
        show(Layer.MAX_BORDERS)
    }

    public fun range(): IntRange = Layer.MIN_BORDERS..Layer.MAX_BORDERS
    """.trimIndent()

private val expectedLimitMessages: List<String> =
    listOf(
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 7),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 8),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MIN_BORDERS", line = 9),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 10),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MIN_BORDERS", line = 11),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 11),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$NOTE_LIMITS.MAX_LENGTH", line = 12),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$NOTE_LIMITS.MIN_LENGTH", line = 13),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 14),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 15),
        limitOffence(file = IN_PRESENTATION + "InLimits.kt", constant = "$LAYER.MIN_BORDERS", line = 16),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MAX_BORDERS", line = 6),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MAX_BORDERS", line = 7),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MIN_BORDERS", line = 8),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MAX_BORDERS", line = 9),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MIN_BORDERS", line = 10),
        limitOffence(file = IN_PRESENTATION + "InOperators.kt", constant = "$LAYER.MAX_BORDERS", line = 10),
        limitOffence(file = OUT_DATA + "OutLimits.kt", constant = "$LAYER.MAX_BORDERS", line = 5),
    )

private fun limitOffence(
    file: String,
    constant: String,
    line: Int,
): String =
    "$file: LP-08 uses domain limit '$constant' at line $line: " +
        "the domain should offer a function that applies the limit"

private fun plantLimitDomains(dir: File) {
    writeFixture(
        root = dir,
        module = "shared-notes/domain",
        path = "knotary/shared/notes/domain/Layer.kt",
        content = LAYER_DOMAIN,
    )
    writeFixture(
        root = dir,
        module = "core-id",
        path = "knotary/core/id/NoteLimits.kt",
        content = NOTE_LIMITS_DOMAIN,
    )
}

private fun plantLimitAdapters(dir: File) {
    writeFixture(
        root = dir,
        module = "shared-notes/in-presentation",
        path = "knotary/shared/notes/inbound/presentation/InLimits.kt",
        content = IN_LIMITS,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/in-presentation",
        path = "knotary/shared/notes/inbound/presentation/InOperators.kt",
        content = IN_OPERATORS,
    )
    writeFixture(
        root = dir,
        module = "shared-notes/out-data",
        path = "knotary/shared/notes/outbound/data/OutLimits.kt",
        content = OUT_LIMITS,
    )
}
