package knotary.architecture

import knotary.buildlogic.TRIGGER
import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A supermodule and its consumers in the graph report: reachable features for `shared`, direct ones for `core`. */
internal data class FanIn(
    val supermodule: String,
    val tier: String,
    val consumers: List<String>,
)

/** SM-06 demotion and SM-07 evolution, read from the graph report that only Gradle can write. */
internal object GraphJudgment {
    private const val FAN_IN = "fan-in: "
    private const val DIRECT_FAN_IN = "direct-fan-in: "

    /** The `fan-in: <supermodule> <tier> <consumer> ...` lines of the graph report. */
    fun fanIns(report: String): List<FanIn> = parse(report = report, prefix = FAN_IN)

    /** The `direct-fan-in: ...` lines: the direct consumers SM-07 compares, not the reachable features. */
    fun directFanIns(report: String): List<FanIn> = parse(report = report, prefix = DIRECT_FAN_IN)

    private fun parse(
        report: String,
        prefix: String,
    ): List<FanIn> =
        report
            .lines()
            .filter { it.startsWith(prefix = prefix) }
            .mapNotNull { line ->
                val words = line.removePrefix(prefix = prefix).split(" ")
                if (words.size < 2) {
                    null
                } else {
                    FanIn(supermodule = words.first(), tier = words[1], consumers = words.drop(n = 2))
                }
            }

    /** SM-06: a `shared-*` with one reachable feature, a `core-*` with one consumer. Orphans hard-fail already. */
    fun demotionCandidates(fanIns: List<FanIn>): List<Offence> =
        fanIns
            .filter { it.tier in setOf("shared", "core") && it.consumers.size == 1 }
            .map { fanIn ->
                val kind =
                    if (fanIn.tier == "shared") {
                        "reachable feature"
                    } else {
                        "consumer"
                    }
                Offence(
                    path = fanIn.supermodule,
                    what = "SM-06 '${fanIn.supermodule}' has only 1 $kind (${fanIn.consumers.single()})",
                )
            }

    /** SM-07: every existing `shared-*` needs a verdict on whether an existing `shared-*` could have absorbed it. */
    fun existingShared(shared: Set<String>): List<Offence> =
        shared
            .sorted()
            .map { Offence(path = it, what = "SM-07 '$it': could an existing shared-* have absorbed this?") }

    /** SM-07: two `shared-*` with identical direct consumer sets. Empty sets are orphans, which hard-fail already. */
    fun identicalConsumerSets(fanIns: List<FanIn>): List<Offence> =
        fanIns
            .filter { it.tier == "shared" && it.consumers.isNotEmpty() }
            .groupBy(keySelector = { it.consumers }, valueTransform = { it.supermodule })
            .filterValues { it.size > 1 }
            .flatMap { (consumers, supermodules) ->
                supermodules.sorted().map { supermodule ->
                    val twins = supermodules.filterNot { it == supermodule }.sorted()
                    Offence(
                        path = supermodule,
                        what = "SM-07 '$supermodule' has the same consumers as ${twins.joinToString()}: $consumers",
                    )
                }
            }.sortedBy { it.path }
}

class GraphJudgmentTest {
    @Test
    @Tag(TRIGGER)
    fun `SM-06 a shared-* or core-* with a single consumer needs a verdict`() {
        val report = locateRepoRoot().resolve(relative = "build/reports/knotary/supermodule-graph.txt").readText()
        assertNone(
            rule = "SM-06: a shared-* with one reachable feature or a core-* with one consumer needs a verdict",
            offences = GraphJudgment.demotionCandidates(fanIns = GraphJudgment.fanIns(report = report)),
            where = ".claude/rules/01-supermodules-dag.md",
        )
    }

    @Test
    @Tag(TRIGGER)
    fun `SM-07 every shared-* or two with identical consumers need a verdict`() {
        val report = locateRepoRoot().resolve(relative = "build/reports/knotary/supermodule-graph.txt").readText()
        val fanIns = GraphJudgment.fanIns(report = report)
        val current = fanIns.filter { it.tier == "shared" }.map { it.supermodule }.toSet()
        val offences =
            GraphJudgment.existingShared(shared = current) +
                GraphJudgment.identicalConsumerSets(fanIns = GraphJudgment.directFanIns(report = report))
        assertNone(
            rule = "SM-07: every shared-* or two shared-* with identical consumers need a verdict",
            offences = offences,
            where = ".claude/rules/01-supermodules-dag.md",
        )
    }

    @Test
    fun `TS-03 SM-06 flags one consumer, not orphans, many or infra`() {
        val report =
            """
            # Knotary Supermodule Graph Report
            fan-in: :shared-notes shared :feature-list
            fan-in: :shared-many shared :feature-list :feature-detail
            fan-in: :shared-orphan shared
            fan-in: :core-id core :app
            fan-in: :core-many core :app :feature-list
            fan-in: :infra-logging infra :app
            STATUS: OK
            """.trimIndent()
        val found = GraphJudgment.demotionCandidates(fanIns = GraphJudgment.fanIns(report = report))
        assertEquals(expected = setOf(":shared-notes", ":core-id"), actual = found.map { it.path }.toSet())
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "SM-06: verdict", offences = found, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        ":shared-notes" to
                            Known.Entry(
                                count = 1,
                                why = ":shared-notes serves one feature, approved by Test 2026-12-30",
                            ),
                        ":core-id" to
                            Known.Entry(count = 1, why = ":core-id serves one module, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "SM-06: verdict", offences = found, where = "rules")
    }

    @Test
    fun `TS-03 SM-07 flags every existing shared-* and an approved entry clears it`() {
        val shared = setOf(":shared-notes", ":shared-old")
        val offences = GraphJudgment.existingShared(shared = shared)
        assertEquals(expected = listOf(":shared-notes", ":shared-old"), actual = offences.map { it.path })
        assertEquals(
            expected = "SM-07 ':shared-notes': could an existing shared-* have absorbed this?",
            actual = offences.first().what,
        )
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "SM-07: verdict", offences = offences, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        ":shared-notes" to
                            Known.Entry(count = 1, why = ":shared-notes is approved, approved by Test 2026-12-30"),
                        ":shared-old" to
                            Known.Entry(count = 1, why = ":shared-old is approved, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "SM-07: verdict", offences = offences, where = "rules")
        assertFailsWith<AssertionError> {
            Known(
                entries =
                    mapOf(
                        pair =
                            ":shared-notes" to
                                Known.Entry(count = 1, why = ":shared-notes is approved, approved by Test 2026-12-30"),
                    ),
            ).assertNone(rule = "SM-07: verdict", offences = offences, where = "rules")
        }
    }

    @Test
    fun `TS-03 SM-07 flags every existing shared-* and twins with identical direct consumers`() {
        val fanIns = GraphJudgment.fanIns(report = SM07_REPORT)
        val current = fanIns.filter { it.tier == "shared" }.map { it.supermodule }.toSet()
        val existing = GraphJudgment.existingShared(shared = current)
        assertEquals(
            expected =
                listOf(
                    ":shared-lone",
                    ":shared-new",
                    ":shared-old",
                    ":shared-orphan-a",
                    ":shared-orphan-b",
                    ":shared-twin-a",
                    ":shared-twin-b",
                ),
            actual = existing.map { it.path },
        )
        val twins = GraphJudgment.identicalConsumerSets(fanIns = GraphJudgment.directFanIns(report = SM07_REPORT))
        assertEquals(expected = setOf(":shared-twin-a", ":shared-twin-b"), actual = twins.map { it.path }.toSet())
        val all = existing + twins
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "SM-07: verdict", offences = all, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        ":shared-old" to
                            Known.Entry(count = 1, why = ":shared-old is approved, approved by Test 2026-12-30"),
                        ":shared-new" to
                            Known.Entry(count = 1, why = ":shared-new is approved, approved by Test 2026-12-30"),
                        ":shared-twin-a" to
                            Known.Entry(
                                count = 2,
                                why = ":shared-twin-a is approved and co-changes, approved by Test 2026-12-30",
                            ),
                        ":shared-twin-b" to
                            Known.Entry(
                                count = 2,
                                why = ":shared-twin-b is approved and co-changes, approved by Test 2026-12-30",
                            ),
                        ":shared-lone" to
                            Known.Entry(count = 1, why = ":shared-lone is approved, approved by Test 2026-12-30"),
                        ":shared-orphan-a" to
                            Known.Entry(count = 1, why = ":shared-orphan-a is approved, approved by Test 2026-12-30"),
                        ":shared-orphan-b" to
                            Known.Entry(count = 1, why = ":shared-orphan-b is approved, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "SM-07: verdict", offences = all, where = "rules")
    }

    @Test
    fun `TS-03 SM-07 compares direct consumers, so a layered pair is not twins and a real pair is`() {
        val report =
            """
            fan-in: :shared-storage shared :feature-a :feature-b
            fan-in: :shared-document shared :feature-a :feature-b
            direct-fan-in: :shared-storage shared :shared-document
            direct-fan-in: :shared-document shared :feature-a :feature-b
            fan-in: :shared-twin-a shared :feature-x :feature-y
            fan-in: :shared-twin-b shared :feature-x :feature-y
            direct-fan-in: :shared-twin-a shared :feature-x :feature-y
            direct-fan-in: :shared-twin-b shared :feature-x :feature-y
            STATUS: OK
            """.trimIndent()
        val twins = GraphJudgment.identicalConsumerSets(fanIns = GraphJudgment.directFanIns(report = report))
        assertEquals(expected = setOf(":shared-twin-a", ":shared-twin-b"), actual = twins.map { it.path }.toSet())
        val reachable = GraphJudgment.identicalConsumerSets(fanIns = GraphJudgment.fanIns(report = report))
        assertEquals(
            expected = setOf(":shared-document", ":shared-storage", ":shared-twin-a", ":shared-twin-b"),
            actual = reachable.map { it.path }.toSet(),
            message = "reachable features still pair the layered modules; only direct consumers decide",
        )
    }

    private companion object {
        val SM07_REPORT =
            """
            fan-in: :shared-old shared :feature-list :feature-detail :feature-studio
            direct-fan-in: :shared-old shared :feature-list :feature-detail :feature-studio
            fan-in: :shared-new shared :feature-list
            direct-fan-in: :shared-new shared :feature-list
            fan-in: :shared-twin-a shared :feature-a :feature-b
            direct-fan-in: :shared-twin-a shared :feature-a :feature-b
            fan-in: :shared-twin-b shared :feature-a :feature-b
            direct-fan-in: :shared-twin-b shared :feature-a :feature-b
            fan-in: :shared-lone shared :feature-c
            direct-fan-in: :shared-lone shared :feature-c
            fan-in: :shared-orphan-a shared
            fan-in: :shared-orphan-b shared
            fan-in: :core-id core :app
            STATUS: OK
            """.trimIndent()
    }
}
