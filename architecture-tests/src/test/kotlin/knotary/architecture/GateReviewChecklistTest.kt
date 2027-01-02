package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.Rule
import knotary.buildlogic.rules.knotaryRules
import knotary.buildlogic.rules.projectRules
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FV-04: the gate's review-only checklist agrees with the rule registry. */
class GateReviewChecklistTest {
    @Test
    fun `FV-04 rejects an LP-08 review-only checklist entry`() {
        val checklist = reviewChecklist()
        assertTrue(actual = "LP-08" in invalidChecklistIds(checklist = "$checklist\n(LP-08)"))
    }

    @Test
    fun `FV-04 gate review checklist names rules whose checks include review`() {
        val checklist = reviewChecklist()
        assertTrue(actual = Regex(pattern = """\(([A-Z]+-\d+)\)""").containsMatchIn(input = checklist))
        assertEquals(expected = emptySet(), actual = invalidChecklistIds(checklist = checklist))
    }

    @Test
    fun `TS-03 FV-04 a project's review checklist file is appended to gate's checklist`(
        @TempDir dir: File,
    ) {
        val gate =
            "Review-only checklist (not provable statically):\n" +
                "  - Crash Test (ST-02): does state placement match survival semantics?\n"
        File(dir, "gate.sh").writeText(text = gate)
        assertEquals(
            expected = gate.substringAfter(delimiter = "Review-only checklist"),
            actual = reviewChecklist(root = dir),
        )
        val project = File(dir, REVIEW_CHECKLIST_PATH)
        project.parentFile.mkdirs()
        val line = "  - Demo text (${fixtureId(number = "01")}): every reply is invented"
        project.writeText(text = "$line\n")
        val checklist = reviewChecklist(root = dir)
        assertTrue(actual = line in checklist, message = checklist)
        assertTrue(actual = "Crash Test (ST-02)" in checklist, message = checklist)
        File(dir, "gate.sh").writeText(text = "Review-only checklist (not provable statically):")
        assertTrue(actual = reviewChecklist(root = dir).contains(other = line), message = reviewChecklist(root = dir))
    }

    @Test
    fun `TS-03 FV-04 a project's review checklist IDs are validated like gate's`() {
        val rule =
            Rule(
                id = fixtureId(number = "01"),
                title = "Secret handling",
                statement = listOf(element = "No secrets in source."),
                why = "A secret in source leaks.",
                check = "Review",
                lane = Lane.Repo,
                fix = "Load it at runtime.",
            )
        val mechanical = rule.copy(id = fixtureId(number = "02"), check = "Konsist.")
        val checklist =
            "Review-only checklist (not provable statically):\n" +
                "  - Secret handling (${fixtureId(number = "01")}): are secrets loaded at runtime?\n" +
                "  - Mechanical (${fixtureId(number = "02")}): read it anyway\n" +
                "  - Skipped (LP-08): read it anyway\n"
        assertEquals(
            expected = setOf(fixtureId(number = "02"), "LP-08"),
            actual = invalidChecklistIds(checklist = checklist, rules = listOf(rule, mechanical)),
        )
    }

    @Test
    fun `TS-03 FV-04 a project rule with a review check passes the checklist`() {
        val rule =
            Rule(
                id = fixtureId(number = "01"),
                title = "Secret handling",
                statement = listOf(element = "No secrets in source."),
                why = "A secret in source leaks.",
                check = "Review",
                lane = Lane.Repo,
                fix = "Load it at runtime.",
            )
        assertEquals(
            expected = emptySet(),
            actual =
                invalidChecklistIds(
                    checklist = "  - Secret handling (${fixtureId(number = "01")}): are secrets loaded at runtime?",
                    rules = listOf(element = rule),
                ),
        )
        assertEquals(
            expected = setOf(element = fixtureId(number = "01")),
            actual = invalidChecklistIds(checklist = "(${fixtureId(number = "01")})", rules = emptyList()),
        )
    }
}

private fun invalidChecklistIds(
    checklist: String,
    rules: List<Rule> =
        (knotaryRules.values.flatten() + projectRules(loader = GateReviewChecklistTest::class.java.classLoader))
            .flatMap { it.sections }
            .flatMap { it.rules },
): Set<String> =
    Regex(pattern = """\(([A-Z]+-\d+)\)""")
        .findAll(input = checklist)
        .map { it.groupValues[1] }
        .filter { id ->
            id == "LP-08" || rules.none { it.id == id && it.check.contains(other = "Review", ignoreCase = true) }
        }.toSet()
