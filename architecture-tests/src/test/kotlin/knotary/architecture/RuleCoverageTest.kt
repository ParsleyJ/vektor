package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.Rule
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RuleCoverageTest {
    @Test
    fun `TS-03 FV-04 planted unchecked rules fail and name every ID`() {
        val sample = rules().first()
        val unchecked = listOf(element = sample.copy(id = fixtureId(number = "91"), check = "Review", trigger = false))
        val failure = assertFailsWith<AssertionError> { assertCovered(rules = unchecked, checklist = "") }
        assertTrue(actual = fixtureId(number = "91") in failure.message.orEmpty())
        val second = sample.copy(id = fixtureId(number = "92"), check = "Left to PR Review", trigger = false)
        val both = assertFailsWith<AssertionError> { assertCovered(rules = unchecked + second, checklist = "") }
        assertTrue(
            actual = listOf(fixtureId(number = "91"), fixtureId(number = "92")).all { it in both.message.orEmpty() },
        )
    }

    @Test
    fun `TS-03 FV-04 accepts named reviews and mechanical checks with review subparts`() {
        val sample = rules().first()
        val covered =
            listOf(
                sample.copy(id = fixtureId(number = "91"), check = "Review", trigger = false),
                sample.copy(
                    id = fixtureId(number = "92"),
                    check = "Konsist. Left to PR Review: the rest.",
                    trigger = false,
                ),
                sample.copy(id = fixtureId(number = "93"), check = "Repo trigger", trigger = true),
            )
        assertCovered(
            rules = covered,
            checklist = "  - Typed errors (${fixtureId(number = "91")}): inspect expected failures",
        )
    }

    @Test
    fun `FV-04 a check that starts with Review is not mechanical, even with a word like test`() {
        val sample = rules().first()
        val reviewed =
            sample.copy(
                id = fixtureId(number = "94"),
                check = "Review: each new test text is invented.",
                trigger = false,
            )
        val failure =
            assertFailsWith<AssertionError> { assertCovered(rules = listOf(element = reviewed), checklist = "") }
        assertTrue(actual = fixtureId(number = "94") in failure.message.orEmpty())
        assertCovered(
            rules = listOf(element = reviewed),
            checklist = "  - Demo text (${fixtureId(number = "94")}): read each line",
        )
        assertCovered(rules = listOf(element = reviewed.copy(trigger = true)), checklist = "")
    }

    @Test
    fun `FV-04 every rule has a mechanical check or a named review-only item`() {
        assertCovered(rules = rules(), checklist = reviewChecklist())
    }
}

private fun rules(): List<Rule> =
    (knotaryRules.values.flatten() + projectRules(loader = RuleCoverageTest::class.java.classLoader))
        .flatMap { it.sections }
        .flatMap { it.rules }

private fun assertCovered(
    rules: List<Rule>,
    checklist: String,
) {
    val named =
        Regex(pattern = """(?m)^.*-\s+.+\(([A-Z]+-\d+)\):.+$""")
            .findAll(input = checklist)
            .map { it.groupValues[1] }
            .toSet()
    val missing =
        rules
            .filter { rule ->
                val check = rule.check.split(regex = Regex(pattern = """(?i)\bleft to\b"""), limit = 2).first()
                val mechanical =
                    rule.lane != Lane.Edit &&
                        (
                            rule.trigger ||
                                (
                                    !check.trimStart().startsWith(prefix = "Review") &&
                                        MECHANICAL.containsMatchIn(input = check)
                                )
                        )
                !mechanical && rule.id !in named
            }.map { it.id }
            .sorted()
    assertEquals(
        expected = emptyList(),
        actual = missing,
        message = "FV-04: rules without a mechanical check or a named review-only checklist item",
    )
}

private val MECHANICAL =
    Regex(
        pattern =
            """(?i)\b(konsist|detekt|build-logic|ktlint|compiler|explicitApi|gate\.sh|gradlew|""" +
                """architecture-tests|test|tests|test assertions|test harness|lanes|checks|convention)\b""",
    )
