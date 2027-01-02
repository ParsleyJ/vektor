package knotary.buildlogic

import knotary.buildlogic.detekt.DetektRuleIds
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `FV-04`: the counted list fails on more findings, on fewer, on none and on what isn't in it. */
class DetektLedgerTest {
    @Test
    fun `TS-03 K-18 counted generic detekt rules use the active rule list`() {
        val problems =
            DetektLedger.problems(
                module = ":a",
                findings = emptyList(),
                known = listOf(element = ":a ReturnCount 1 old"),
                modules = setOf(element = ":a"),
                rules = listOf(element = "style ReturnCount GL-03"),
            )
        assertTrue(actual = problems.single().endsWith(suffix = "→ .claude/rules/kotlin-style.md"))
        assertTrue(actual = problems.single().startsWith(prefix = "GL-03:"))
    }

    @Test
    fun `TS-03 K-07 counted mismatches name the rule file`() {
        assertEquals(expected = emptyList(), actual = problems(found = 2, ":a MagicNumber 2 old sizes"))
        for (found in listOf(0, 1, 3)) {
            assertTrue(
                actual =
                    problems(found = found, ":a MagicNumber 2 old sizes").first().endsWith(
                        suffix = "→ .claude/rules/kotlin-style.md",
                    ),
            )
        }
    }

    @Test
    fun `TS-03 K-18 detekt findings end with the rule file`() {
        val finding = DetektFinding(file = "A.kt", line = 1, column = 1, rule = "MagicNumber", message = "number")
        val rules = listOf(element = "style MagicNumber K-07")
        assertEquals(expected = emptyList(), actual = DetektLedger.labelled(findings = emptyList(), rules = rules))
        val labelled = DetektLedger.labelled(findings = listOf(element = finding), rules = rules).single()
        assertTrue(actual = labelled.message.endsWith(suffix = "→ .claude/rules/kotlin-style.md"))
    }

    /** K-18: a finding names its rule ID and its rule's limits; an ID that its message names comes first. */
    @Test
    fun `a finding names its rule ID and limits`() {
        val finding = DetektFinding(file = "src/A.kt", line = 1, column = 1, rule = "LongMethod", message = "long")
        val rules =
            listOf(
                DetektRuleIds.HEADER,
                "complexity LongMethod K-18 allowedLines=60",
                "style MagicNumber K-07",
                "style ForbiddenMethodCall GL-03",
            )

        val labelled =
            DetektLedger.labelled(
                findings =
                    listOf(
                        finding,
                        finding.copy(rule = "MagicNumber"),
                        finding.copy(rule = "Other"),
                        finding.copy(rule = "ForbiddenMethodCall", message = "forbidden: K-09: Use if."),
                    ),
                rules = rules,
            )

        assertEquals(
            expected =
                listOf(
                    "src/A.kt:1:1 LongMethod: long [K-18 allowedLines=60] → .claude/rules/kotlin-style.md",
                    "src/A.kt:1:1 MagicNumber: long [K-07] → .claude/rules/kotlin-style.md",
                    "src/A.kt:1:1 Other: long [no rule ID]",
                    "src/A.kt:1:1 ForbiddenMethodCall: forbidden: K-09: Use if. [K-09] → .claude/rules/kotlin-style.md",
                ),
            actual = labelled.map { it.toString() },
        )
    }

    @Test
    fun `the exact count passes`() {
        assertEquals(expected = emptyList(), actual = problems(found = 2, ":a MagicNumber 2 old sizes"))
        assertEquals(expected = emptyList(), actual = problems(found = 0))
        assertEquals(
            expected = emptyList(),
            actual = problems(found = 0, "", "# a remark", ":b MagicNumber 9 another module's"),
        )
    }

    @Test
    fun `any other count fails`() {
        assertContains(
            charSequence = problems(found = 3, ":a MagicNumber 2 old sizes").first(),
            other = "found 3, config/detekt/known.txt allows 2",
        )
        assertContains(
            charSequence = problems(found = 1, ":a MagicNumber 2 old sizes").single(),
            other = "only 1 left, write that instead of 2",
        )
        assertContains(
            charSequence = problems(found = 0, ":a MagicNumber 2 old sizes").single(),
            other = "no finding left, take its line out",
        )
        assertEquals(
            expected = listOf(element = "src/A.kt:1:1 MagicNumber: 42"),
            actual =
                problems(found = 1, ":a UnsafeAs 1 old casts").filter {
                    "42" in it
                },
        )
    }

    @Test
    fun `a rule over its count shows a few findings, so that the next rule stays in view`() {
        val problems = problems(found = 40, ":a MagicNumber 12 old sizes", ":a UnsafeAs 1 old casts")
        assertEquals(
            expected =
                "K-07: :a MagicNumber: found 40, config/detekt/known.txt allows 12 → .claude/rules/kotlin-style.md",
            actual = problems.first(),
        )
        assertEquals(expected = "  35 more", actual = problems[6])
        assertContains(charSequence = problems[7], other = ":a UnsafeAs: no finding left")
        assertEquals(expected = 6, actual = problems(found = 5).size, message = "all five and the count")
    }

    @Test
    fun `a planned line may count more than there is, until its code has come`() {
        val planned = ":a MagicNumber 2 planned: sizes"
        for (found in 0..1) {
            assertEquals(expected = emptyList(), actual = problems(found = found, planned))
        }
        assertContains(charSequence = problems(found = 2, planned).single(), other = "take 'planned: ' out")
        assertContains(charSequence = problems(found = 3, planned).first(), other = "found 3")
        assertEquals(expected = emptyList(), actual = problems(found = 0, ":new MagicNumber 2 planned: sizes"))
    }

    @Test
    fun `a line that means nothing fails`() {
        assertContains(
            charSequence = problems(found = 0, ":a MagicNumber 0 none").single(),
            other = "not `module rule count reason`",
        )
        assertContains(
            charSequence = problems(found = 2, ":a MagicNumber 2").first(),
            other = "not `module rule count reason`",
        )
        assertContains(
            charSequence = problems(found = 0, ":gone MagicNumber 1 old").single(),
            other = "there is no module :gone",
        )
        assertContains(
            charSequence = problems(found = 1, ":a MagicNumber 1 old", ":a MagicNumber 1 old").single(),
            other = "is there twice",
        )
    }

    private fun problems(
        found: Int,
        vararg known: String,
    ): List<String> =
        DetektLedger.problems(
            module = ":a",
            findings =
                List(size = found) {
                    DetektFinding(file = "src/A.kt", line = it + 1, column = 1, rule = "MagicNumber", message = "42")
                },
            known = known.toList(),
            modules = setOf(":a", ":b"),
        )
}
