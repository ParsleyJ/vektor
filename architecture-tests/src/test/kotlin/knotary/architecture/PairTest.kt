package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import com.lemonappdev.konsist.api.provider.KoConstructorProvider
import com.lemonappdev.konsist.api.provider.KoNameProvider
import com.lemonappdev.konsist.api.provider.KoPropertyProvider
import com.lemonappdev.konsist.api.provider.KoReceiverTypeProvider
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

internal object PairChecks {
    private val PAIR: Regex = Regex(pattern = """\b(Pair|Triple)<""")

    /**
     * What code outside a file, a function or a private class can see. Overrides don't count: their type is given.
     * A property from a constructor counts once.
     */
    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            val functions =
                file
                    .functions(
                        includeNested = true,
                        includeLocal = false,
                    ).filterNot { it.hasOverrideModifier || ScopeHelpers.isPrivate(declaration = it) }
            val classes = file.classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
            val seen =
                functions.map { "function '${fullName(of = it)}' returns '${it.returnType?.text.orEmpty()}'" } +
                    functions.flatMap { fn -> fn.parameters.map { "'${it.name}: ${it.type.text}' in '${fn.name}'" } } +
                    seenProperties(of = file).map { "'$it'" } +
                    classes.flatMap { cls -> seenIn(declaration = cls).map { "'$it' in '${cls.name}'" } }
            seen
                .filter { PAIR.containsMatchIn(input = it) }
                .map { Offence(path = ScopeHelpers.relPath(file = file), what = "K-05 $it") }
        }

    private fun seenIn(declaration: KoClassAndInterfaceAndObjectDeclaration): Set<String> {
        val constructors = (declaration as? KoConstructorProvider)?.constructors.orEmpty()
        val parameters =
            constructors
                .filterNot { ScopeHelpers.isPrivate(declaration = it) }
                .flatMap { it.parameters }
                .filterNot { it.hasModifier(modifier = KoModifier.OVERRIDE) }
        return seenProperties(of = declaration) + parameters.map { "${it.name}: ${it.type.text}" }
    }

    private fun seenProperties(of: KoPropertyProvider): Set<String> =
        of
            .properties(includeNested = false)
            .filterNot { it.hasOverrideModifier || ScopeHelpers.isPrivate(declaration = it) }
            .map { "${fullName(of = it)}: ${it.type?.text.orEmpty()}" }
            .toSet()

    private fun <T> fullName(of: T): String where T : KoReceiverTypeProvider, T : KoNameProvider =
        of.receiverType?.let { "${it.text}." }.orEmpty() + of.name
}

class PairTest {
    @Test
    fun `K-05 zero Pair or Triple in public or internal signatures`() {
        assertNone(
            rule = "K-05: Keep Pair and Triple out of public and internal contracts",
            offences = PairChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 K-05 catches pairs that others see, not those in a private class or a function`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Pairs.kt",
            content =
                """
                internal val top: Map<Int, Pair<Int, Int>> = emptyMap()
                private val own: Pair<Int, Int> = 1 to 2
                val keys: KeyPair<Int> = KeyPair(1)
                fun given(ends: Triple<Int, Int, Int>) {
                    val local: Pair<Int, Int> = 1 to 2
                    class Local(val kept: Pair<Int, Int>) { fun again(): Pair<Int, Int> = kept }
                }
                private fun alone(): Pair<Int, Int> = 1 to 2
                internal class Seen(val both: Pair<Int, Int>, private val taken: Pair<Int, Int>, plain: Pair<Int, Int>) {
                    private val hidden: Pair<Int, Int> = both
                    fun inside(): Pair<Int, Int> = 1 to 2
                }
                class Taken(override val given: Pair<Int, Int>) : Library() {
                    override val held: Pair<Int, Int> = given
                    override fun ends(both: Pair<Int, Int>): Pair<Int, Int> = both
                    fun own(): Pair<Int, Int> = given
                }
                fun Pair<Int, Int>.width(): Int = second - first
                fun List<Int>.head(): Int = first()
                val Pair<Int, Int>.height: Int get() = second
                class Made private constructor(val shown: Pair<Int, Int>, private val closed: Pair<Int, Int>)
                interface Shape { val ends: Pair<Int, Int>? }
                private class Hidden(val member: Pair<Int, Int>) {
                    fun member(): Pair<Int, Int> = 1 to 2
                    class Nested { fun deeper(): Pair<Int, Int> = 1 to 2 }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "K-05 'Pair<Int, Int>.height: Int'",
                    "K-05 'both: Pair<Int, Int>' in 'Seen'",
                    "K-05 'ends: Pair<Int, Int>?' in 'Shape'",
                    "K-05 'ends: Triple<Int, Int, Int>' in 'given'",
                    "K-05 'plain: Pair<Int, Int>' in 'Seen'",
                    "K-05 'shown: Pair<Int, Int>' in 'Made'",
                    "K-05 'taken: Pair<Int, Int>' in 'Seen'",
                    "K-05 'top: Map<Int, Pair<Int, Int>>'",
                    "K-05 function 'Pair<Int, Int>.width' returns 'Int'",
                    "K-05 function 'inside' returns 'Pair<Int, Int>'",
                    "K-05 function 'own' returns 'Pair<Int, Int>'",
                ),
            actual = PairChecks.check(files = files).map { it.what }.sorted(),
        )
    }
}
