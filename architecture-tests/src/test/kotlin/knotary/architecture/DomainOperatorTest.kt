package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import knotary.buildlogic.rules.knotaryRules
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal object DomainOperatorChecks {
    /** K-11: domain functions use names rather than operators, apart from equality, comparison and use cases. */
    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filter { ScopeHelpers.classifyFile(file = it)?.zone == Zone.DOMAIN }
            .flatMap { file ->
                file
                    .functions(includeNested = true, includeLocal = true)
                    .filter { it.hasOperatorModifier || it.hasModifier(modifier = KoModifier.INFIX) }
                    .filterNot { fn ->
                        val owner = fn.containingDeclaration
                        (fn.name in setOf("equals", "compareTo") && !fn.hasModifier(modifier = KoModifier.INFIX)) ||
                            (
                                fn.name == "invoke" && fn.hasOperatorModifier && fn.receiverType == null &&
                                    !fn.hasModifier(modifier = KoModifier.INFIX) &&
                                    owner is KoClassAndInterfaceAndObjectDeclaration &&
                                    (owner !is KoObjectDeclaration || !owner.hasCompanionModifier)
                            )
                    }.map { Offence(path = ScopeHelpers.relPath(file = file), what = "K-11 ${it.name}") }
            }
}

class DomainOperatorTest {
    @Test
    fun `K-11 domain uses named functions`() {
        assertNone(
            rule = "K-11: No custom operators or infix functions in domain",
            offences = DomainOperatorChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/kotlin-style.md",
        )
    }

    @Test
    fun `TS-03 K-11 rejects custom domain operators and infix functions`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Calls.kt",
            content =
                """
                class Value {
                    operator fun plus(other: Value): Value = this
                    infix fun merge(other: Value): Value = this
                    operator fun compareTo(other: Value): Int = 0
                }
                class LoadUseCase { operator fun invoke(): Int = 0 }
                // operator fun minus(x: Value): Value = x
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf("K-11 plus", "K-11 merge"),
            actual = DomainOperatorChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-11 permits operator invoke only in domain`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Calls.kt",
            content =
                """
                class Value {
                    infix fun invoke(other: Value): Value = this
                    infix fun compareTo(other: Value): Int = 0
                    operator fun Value.invoke(): Value = this
                    companion object { operator fun invoke(): Value = Value() }
                }
                operator fun Value.invoke(): Value = this
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 5, actual = DomainOperatorChecks.check(files = files).size)
    }

    @Test
    fun `K-11 names ST-01 for statelessness`() {
        val rule =
            knotaryRules.values
                .flatten()
                .flatMap { it.sections }
                .flatMap { it.rules }
                .single { it.id == "K-11" }
        assertTrue(
            actual = rule.statement.any { "(stateless: `ST-01`)" in it },
            message = "${rule.statement}",
        )
    }
}
