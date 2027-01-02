package com.parsleyj.vektor.conformance

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The traceability gate: loads the SVG 1.1 requirement catalog under
 * `docs/conformance/svg11/`, scans every module's test sources for `@covers`
 * markers, and asserts the mapping is sound —
 *
 *  1. no `@covers` marker names an id absent from the catalog;
 *  2. every `implemented` requirement is covered by ≥1 test;
 *  3. no `backlog` (partial / not-implemented) requirement has a marker
 *     (acquiring one is the signal to graduate its status);
 *  4. every `excluded` requirement justifies itself in `notes`.
 *
 * Enforcement is graduated the same way the resvg suite's floors are: only
 * `implemented` requirements carry a hard coverage obligation, so newly
 * ingested chapters can land as backlog without breaking CI, and a requirement
 * is graduated to `implemented` only when its test is written.
 */
class ConformanceTraceabilityTest {
    @Test
    fun `every implemented SVG requirement maps to a covering test`() {
        val root = findRepoRoot().let(block = ::assertNotNull)
        val requirements = loadCatalog(repoRoot = root)
        assertTrue(
            actual = requirements.isNotEmpty(),
            message = "no requirements loaded from docs/conformance/svg11 — catalog missing or empty",
        )

        val markers = scanMarkers(repoRoot = root)
        val result = evaluateCoverage(requirements = requirements, markers = markers)

        assertTrue(
            actual = result.ok,
            message = buildReport(requirements = requirements, markers = markers, result = result),
        )
    }

    /**
     * Characterization guard (GREEN from the start): proves the gate actually
     * bites. A synthetic `implemented` requirement with no marker must land in
     * [CoverageResult.uncoveredImplemented], so the coverage obligation cannot
     * be silently loosened.
     */
    @Test
    fun `checker flags an implemented requirement that has no covering test`() {
        val orphan =
            Requirement(
                id = RequirementId(value = "SVG11.0.0.00"),
                chapter = 0,
                section = "0.0",
                anchor = null,
                level = Level.MUST,
                text = "synthetic requirement used only to prove the gate bites",
                textSha = null,
                status = Status.Implemented,
                notes = "",
                adr = null,
            )

        val result = evaluateCoverage(requirements = listOf(element = orphan), markers = emptyMap())

        assertFalse(actual = result.ok, message = "an implemented requirement with no test must fail the check")
        assertTrue(
            actual = result.uncoveredImplemented.any { it.id == orphan.id },
            message = "the uncovered requirement must be named; got ${result.uncoveredImplemented}",
        )
    }

    /**
     * Characterization guard: a backlog requirement that acquires a marker is
     * reported for graduation rather than silently passing.
     */
    @Test
    fun `checker flags a backlog requirement that acquired a marker`() {
        val backlog =
            Requirement(
                id = RequirementId(value = "SVG11.0.0.01"),
                chapter = 0,
                section = "0.0",
                anchor = null,
                level = Level.MUST,
                text = "synthetic backlog requirement",
                textSha = null,
                status = Status.NotImplemented,
                notes = "",
                adr = null,
            )
        val markers = mapOf(pair = backlog.id to setOf(element = TestRef(file = "Fake.kt", line = 1)))

        val result = evaluateCoverage(requirements = listOf(element = backlog), markers = markers)

        assertFalse(actual = result.ok, message = "a marked backlog requirement must be flagged for graduation")
        assertTrue(actual = result.markedBacklog.any { it.id == backlog.id })
    }
}

private fun buildReport(
    requirements: List<Requirement>,
    markers: Map<RequirementId, Set<TestRef>>,
    result: CoverageResult,
): String =
    buildString {
        val covered = requirements.count { it.status is Status.Enforced && it.id in markers }
        val implemented = requirements.count { it.status is Status.Enforced }
        val backlog = requirements.count { it.status is Status.Backlog }
        val excluded = requirements.count { it.status is Status.Excluded }
        appendLine(value = "SVG 1.1 conformance traceability check failed.")
        appendLine(
            value =
                "catalog: ${requirements.size} requirements " +
                    "($implemented implemented, $backlog backlog, $excluded excluded); " +
                    "$covered/$implemented implemented requirements covered.",
        )
        if (result.uncoveredImplemented.isNotEmpty()) {
            appendLine(value = "- implemented but UNCOVERED (add a @covers test, or lower the status):")
            result.uncoveredImplemented.forEach { appendLine(value = "    ${it.id}  (§${it.section})  ${it.text}") }
        }
        if (result.danglingMarkers.isNotEmpty()) {
            appendLine(value = "- @covers markers naming UNKNOWN ids (typo / stale id):")
            result.danglingMarkers.forEach { entry ->
                appendLine(value = "    ${entry.key}  at ${entry.value.joinToString()}")
            }
        }
        if (result.markedBacklog.isNotEmpty()) {
            appendLine(value = "- backlog requirements that have a test — GRADUATE them to implemented:")
            result.markedBacklog.forEach { appendLine(value = "    ${it.id}  (${statusToken(status = it.status)})") }
        }
        if (result.unjustifiedExclusions.isNotEmpty()) {
            appendLine(value = "- excluded requirements missing a `notes` justification:")
            result.unjustifiedExclusions.forEach { appendLine(value = "    ${it.id}") }
        }
    }

private fun statusToken(status: Status): String =
    when (status) {
        Status.Implemented -> "implemented"
        Status.Partial -> "partial"
        Status.NotImplemented -> "not-implemented"
        Status.OutOfScope -> "out-of-scope"
        Status.NotTestable -> "not-testable"
    }
