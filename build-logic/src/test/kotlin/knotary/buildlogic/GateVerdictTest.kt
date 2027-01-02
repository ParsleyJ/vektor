package knotary.buildlogic

import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** GV-01's verdict path in `gate.sh`: what may ship with its code, and what still needs its own PR. */
class GateVerdictTest : GateRepository() {
    @BeforeEach
    fun `a project with Knotary on main, and a branch`() {
        git("init", "--quiet", "--initial-branch=main")
        write(path = "README.md", text = "a project")
        commitOnMain()
        copyGate()
        write(path = RULE, text = "- **GV-01 — Rule-Change Isolation**")
        write(path = PROPERTIES, text = "knotary.version=2.2\n")
        declare(block = BLOCK, modules = TSV)
        write(path = DETEKT, text = "# known\n:core-id MagicNumber 2 old\n")
        write(path = KNOWN, text = known(size = 3))
        write(path = "core-id/Id.kt", text = "class Id")
        commitOnMain()
        git("switch", "--quiet", "-c", "work")
    }

    @Test
    fun `TS-03 GV-01 the gate lists judge verdicts for trigger rules`() {
        triggerRule(rule = "K-06")
        val place = "core-id/Id.kt"
        write(path = place, text = "class Id(val value: Int)")
        val entry = entry(place = place, count = 1, why = JUDGE)
        write(
            path = KNOWN,
            text = knownWith(rules = listOf(element = ruleWith(rule = "K-06", entries = listOf(element = entry)))),
        )
        val output = assertPasses()
        assertTrue(actual = "signed verdicts" in output && JUDGE in output, message = output)
    }

    @Test
    fun `TS-03 GV-01 the gate lists a judge approval when an existing count stays the same`() {
        val place = "core-id/Id.kt"
        val previous =
            ruleWith(rule = "K-06", entries = listOf(element = entry(place = place, count = 1, why = SECOND)))
        triggerRule(rule = "K-06", base = listOf(element = KNOWN to knownWith(rules = listOf(element = previous))))
        val replacement =
            ruleWith(rule = "K-06", entries = listOf(element = entry(place = place, count = 1, why = JUDGE)))
        write(path = KNOWN, text = knownWith(rules = listOf(element = replacement)))
        val output = assertPasses()
        assertTrue(actual = "judge approvals" in output && JUDGE in output, message = output)
    }

    @Test
    fun `TS-03 GV-01 a listed judge cannot approve a non-trigger exception`() {
        val place = "core-id/Id.kt"
        val entry = entry(place = place, count = 1, why = JUDGE)
        val ledger = knownWith(rules = listOf(element = ruleWith(rule = "K-02", entries = listOf(element = entry))))
        write(
            path = KNOWN,
            text =
                ledger.replace(
                    oldValue = "\"A Person\"",
                    newValue = "\"A Person\", \"judge:knotary-arch-decision-judge\"",
                ),
        )
        assertUnapproved(line = "$place K-02: 0 -> 1")
    }

    @Test
    fun `TS-03 GV-01 a raised place of a trigger rule is added, not moved, so it needs a new signature`() {
        val base =
            ruleWith(
                rule = "K-06",
                entries = listOf(element = entry(place = "a/A.kt", count = 1, why = "old lookup, $APPROVAL")),
            )
        triggerRule(rule = "K-06", base = listOf(element = KNOWN to knownWith(rules = listOf(element = base))))
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "K-06",
                                    entries =
                                        listOf(
                                            element = entry(place = "a/B.kt", count = 1, why = "nobody was asked"),
                                        ),
                                ),
                        ),
                ),
        )
        assertUnapproved(line = "a/B.kt K-06: 0 -> 1")
        write(path = "a/B.kt", text = "class B")
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "K-06",
                                    entries =
                                        listOf(
                                            element = entry(place = "a/B.kt", count = 1, why = "new lookup, $SECOND"),
                                        ),
                                ),
                        ),
                ),
        )
        val output = assertPasses()
        assertTrue(actual = "signed verdicts" in output && "  a/B.kt K-06: 0 -> 1" in output, message = output)
    }

    @Test
    fun `TS-03 GV-01 a lowered place is moved even when the rule grows`() {
        val base =
            ruleWith(
                rule = "K-06",
                entries =
                    listOf(
                        element =
                            entry(
                                place = "a/A.kt",
                                count = 1,
                                why = "old lookup, approved by A Person 2027-01-30",
                            ),
                    ),
            )
        triggerRule(rule = "K-06", base = listOf(element = KNOWN to knownWith(rules = listOf(element = base))))
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        write(path = "a/A.kt", text = "class A")
        write(path = "a/B.kt", text = "class B")
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "K-06",
                                    entries =
                                        listOf(
                                            element = entry(place = "a/B.kt", count = 2, why = "new lookup, $SECOND"),
                                        ),
                                ),
                        ),
                ),
        )
        val output = assertPasses()
        assertTrue(actual = "exceptions that moved" in output && "  a/A.kt K-06: 1 -> 0" in output, message = output)
        assertTrue(actual = "  a/B.kt K-06: 0 -> 2" in output, message = output)
    }

    @Test
    fun `TS-03 GV-01 a verdict that names a module ships when a changed file lies under its folder`() {
        triggerRule(rule = "SM-07")
        write(path = "shared-new/src/main/kotlin/New.kt", text = "class New")
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "SM-07",
                                    entries =
                                        listOf(
                                            element =
                                                entry(
                                                    place = ":shared-new",
                                                    count = 1,
                                                    why = "new module, $SECOND",
                                                ),
                                        ),
                                ),
                        ),
                ),
        )
        val output = assertPasses()
        assertTrue(actual = "  :shared-new SM-07: 0 -> 1" in output, message = output)
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "SM-07",
                                    entries =
                                        listOf(
                                            element =
                                                entry(
                                                    place = ":shared-other",
                                                    count = 1,
                                                    why = "new module, $SECOND",
                                                ),
                                        ),
                                ),
                        ),
                ),
        )
        assertFails(KNOWN)
    }

    @Test
    fun `TS-03 GV-01 a verdict that names a nested module turns it into a folder`() {
        triggerRule(rule = "FP-04")
        write(path = "core-draw/domain/src/main/kotlin/Draw.kt", text = "class Draw")
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "FP-04",
                                    entries =
                                        listOf(
                                            element =
                                                entry(
                                                    place = ":core-draw:domain",
                                                    count = 1,
                                                    why = "same name, $SECOND",
                                                ),
                                        ),
                                ),
                        ),
                ),
        )
        assertPasses()
    }

    @Test
    fun `TS-03 GV-01 a planned entry never takes the verdict path`() {
        triggerRule(rule = "K-06")
        write(path = "core-id/Id.kt", text = "class Id(val value: Int)")
        write(
            path = KNOWN,
            text =
                knownWith(
                    rules =
                        listOf(
                            element =
                                ruleWith(
                                    rule = "K-06",
                                    entries =
                                        listOf(
                                            element =
                                                entry(
                                                    place = "core-id/Id.kt",
                                                    count = 1,
                                                    why = "planned: nullable lookup, $SECOND",
                                                ),
                                        ),
                                ),
                        ),
                ),
        )
        assertFails(KNOWN)
    }

    @Test
    fun `TS-03 GV-01 an approval starts the reason or follows a comma, and names a listed approver`() {
        write(path = DETEKT, text = "# known\n:core-id MagicNumber 3 not approved by A Person 2027-01-31\n")
        assertUnapproved(line = ":core-id MagicNumber: 2 -> 3")
        write(path = DETEKT, text = "# known\n:core-id MagicNumber 3 old, approved by Claude 2027-01-31\n")
        assertUnapproved(line = ":core-id MagicNumber: 2 -> 3")
        write(path = DETEKT, text = "# known\n:core-id MagicNumber 3 old, $APPROVAL\n")
        assertPasses()
    }

    @Test
    fun `TS-03 GV-01 the gate reads a long list of changed files through the pipe`() {
        val deep =
            "docs/a-long-list-of-changed-files/" +
                listOf("x", "y", "z", "w").joinToString(separator = "/") { it.repeat(n = 120) }
        for (number in 1..3000) {
            write(path = "$deep/$number.md", text = "text")
        }
        assertPasses()
    }

    private fun assertUnapproved(line: String) {
        val (code, output) = gate()
        assertEquals(expected = 1, actual = code, message = output)
        assertTrue(actual = "a person approves" in output && "  $line" in output, message = output)
    }

    /** One rule of the ledger, with its entries, as `KnownEntries.kt` writes them out in full. */
    private fun ruleWith(
        rule: String,
        entries: List<String>,
    ): String = "\"$rule\" to Known(entries = mapOf(${entries.joinToString(separator = ", ")}))"

    /** The fixture's base ledger plus [rules]. */
    private fun knownWith(rules: List<String>): String =
        """
        object KnownEntries {
            public val approvers: Set<String> = setOf("A Person")
            public val byRule: Map<String, Known> = mapOf(
                "GL-03" to Known(entries = mapOf("a/B.kt" to Known.Entry(count = 1, why = "x"), "a/C.kt" to Known.Entry(count = 3, why = "y"))),
                "FP-05" to Known(entries = mapOf("a/C.kt" to Known.Entry(count = 9, why = "z"))),
                ${rules.joinToString(separator = ",")}
            )
        }
        """

    private fun entry(
        place: String,
        count: Int,
        why: String,
    ): String = """"$place" to Known.Entry(count = $count, why = "$why")"""

    private fun known(size: Int): String =
        """
        object KnownEntries {
            public val approvers: Set<String> = setOf("A Person")
            public val byRule: Map<String, Known> = mapOf(
                "GL-03" to Known(entries = mapOf("a/B.kt" to Known.Entry(count = 1, why = "x"), "a/C.kt" to Known.Entry(count = $size, why = "y"))),
                "FP-05" to Known(entries = mapOf("a/C.kt" to Known.Entry(count = 9, why = "z"))),
            )
        }
        """

    /** Commits [files] on main, so what the test writes after this is the pull request under test. */
    private fun commitToBase(files: List<Pair<String, String>>) {
        for ((path, text) in files) {
            write(path = path, text = text)
        }
        git("switch", "--quiet", "main")
        commitOnMain()
    }

    /** A rule with a judgment trigger in the base: its check heading carries the marker `gate.sh` reads. */
    private fun triggerRule(
        rule: String,
        base: List<Pair<String, String>> = emptyList(),
    ) {
        commitToBase(files = listOf(element = TRIGGER_RULE to triggerMarker(rule = rule)) + base)
    }

    /** The check heading of a rule with a judgment trigger, as `writeRules` renders it. */
    private fun triggerMarker(rule: String): String =
        "### $rule — A rule with a judgment trigger\n\n" +
            "**Check (Repo lane, trigger):** Repo trigger: a finding needs a verdict.\n"

    private companion object {
        const val RULE = ".claude/rules/04-verification.md"
        const val DETEKT = "config/detekt/known.txt"
        const val PROPERTIES = "gradle.properties"
        const val KNOWN = "architecture-tests/src/KnownEntries.kt"
        const val TRIGGER_RULE = ".claude/rules/kotlin-contracts.md"
        const val APPROVAL = "approved by A Person 2027-01-31"
        const val SECOND = "approved by A Person 2027-02-01"
        const val JUDGE = "approved by judge:knotary-arch-decision-judge 2026-12-31 case:000000000000: finding"
    }
}
