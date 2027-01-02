package knotary.buildlogic.detekt

import knotary.buildlogic.rules.knotaryRules
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** K-18: every rule that Detekt runs serves a Knotary rule, and the list of them names their limits. */
class DetektRuleIdsTest {
    @Test
    fun `TS-03 K-18 an active rule whose set has no rule ID fails`() {
        val error =
            assertFailsWith<IllegalStateException> {
                DetektRuleIds.lines(
                    active =
                        listOf(
                            element =
                                ActiveRule(
                                    set = "libraries",
                                    rule = "LibraryCodeMustSpecifyReturnType",
                                    limits = emptyList(),
                                ),
                        ),
                )
            }

        assertContains(charSequence = error.message.orEmpty(), other = "libraries LibraryCodeMustSpecifyReturnType")
    }

    @Test
    fun `a rule gets its set's rule ID, or a narrower one, or those its reasons name, and its limits`() {
        val lines =
            DetektRuleIds.lines(
                active =
                    listOf(
                        ActiveRule(set = "style", rule = "MagicNumber", limits = emptyList()),
                        ActiveRule(set = "style", rule = "UnusedImport", limits = emptyList()),
                        ActiveRule(
                            set = "style",
                            rule = "ForbiddenMethodCall",
                            limits = emptyList(),
                            named = listOf("K-09", "CT-05", "K-09", "CT-04"),
                        ),
                        ActiveRule(
                            set = "complexity",
                            rule = "LongMethod",
                            limits = listOf(element = "allowedLines=60"),
                        ),
                    ),
            )

        assertEquals(
            expected =
                listOf(
                    DetektRuleIds.HEADER,
                    "complexity LongMethod K-18 allowedLines=60",
                    "style ForbiddenMethodCall CT-04,CT-05,K-09",
                    "style MagicNumber K-07",
                    "style UnusedImport GL-03",
                ),
            actual = lines,
        )
    }

    /** The list that a build writes from Detekt's own settings below Knotary's: what they switch off is not in it. */
    @Test
    fun `the list holds the rules that Knotary's settings leave active`(
        @TempDir dir: File,
    ) {
        val lines = activeRules(dir = dir)

        assertEquals(expected = DetektRuleIds.HEADER, actual = lines.first())
        val expected =
            listOf(
                "complexity LongMethod K-18 allowedLines=60",
                "complexity LongParameterList K-18 allowedConstructorParameters=6 allowedFunctionParameters=5",
                "style MagicNumber K-07",
                "knotary DomainDestructuring K-08",
                "knotary MagicNumberInProperty K-07",
                "style ForbiddenMethodCall CT-04,CT-05,K-09",
                "style ForbiddenMethodCall/commonMain KMP-01",
                "style ForbiddenImport K-14",
            )
        assertEquals(expected = emptyList(), actual = expected - lines.toSet())
        val off = listOf("MatchingDeclarationName", "ReturnCount", "MaxLineLength")
        assertEquals(
            expected = emptyList(),
            actual = lines.filter { line -> off.any { " $it " in line } },
        )
    }

    /**
     * FV-04: the rule IDs that `DetektRuleIds` gives a rule set or rule are Knotary's, and a rule given its own runs.
     * The IDs that Detekt's reasons name are checked in `:architecture-tests`, which also knows a project's rules.
     */
    @Test
    fun `only Knotary's rule IDs label a rule set or rule, and only rules that Detekt runs get their own`(
        @TempDir dir: File,
    ) {
        val listed = activeRules(dir = dir).drop(n = 1).map { it.split(" ")[1] }.toSet()

        assertEquals(
            expected = emptyList(),
            actual =
                unknown(
                    ids =
                        DetektRuleIds.sets.values + DetektRuleIds.rules.values,
                ),
        )
        assertEquals(expected = emptySet(), actual = DetektRuleIds.rules.keys - listed)
    }

    @Test
    fun `TS-03 an ID that no rule of Knotary's has is named`() {
        assertEquals(expected = listOf(element = "CT-40"), actual = unknown(ids = listOf("CT-40", "K-03")))
    }

    /** Of [ids], those that none of Knotary's rules has. */
    private fun unknown(ids: Collection<String>): List<String> =
        ids.distinct() -
            knotaryRules.values
                .flatten()
                .flatMap { it.sections }
                .flatMap { it.rules }
                .map { it.id }
                .toSet()

    /** The list that a build writes from Detekt's own settings below Knotary's. */
    private fun activeRules(dir: File): List<String> {
        val config = File(System.getProperty("knotary.repository"), "config/detekt/detekt.yml")
        val list = File(dir, "detekt-rules.txt")
        val process =
            ProcessBuilder(
                "java",
                "-cp",
                System.getProperty("knotary.detektClasspath"),
                "knotary.buildlogic.detekt.ActiveRulesKt",
                config.path,
                list.path,
            ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(expected = 0, actual = process.waitFor(), message = output)
        return list.readLines()
    }
}
