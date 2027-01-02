package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pure-logic tests for the [SvgIssues] handle.
 *
 * These tests run in `commonTest` (no Skiko composition required) because
 * [SvgIssues] uses `SnapshotStateList` which is legal to read and write
 * outside a composition snapshot — only the recomposition-subscription
 * behaviour requires a composer. Every test here exercises the
 * append/clear/read contract as a plain object.
 *
 * Characterization pins for the handle's contract, giving [RasterizeResultTest]
 * (render-side) and [RememberSvgIssuesTest] (composition) a solid foundation.
 */
class SvgIssuesTest {
    // ------------------------------------------------------------------
    // T1 — report appends in order
    // ------------------------------------------------------------------

    /**
     * Calling [SvgIssues.report] twice appends both issues in emission order.
     * Verifies the basic append contract of the backing [SnapshotStateList].
     */
    @Test
    fun `report appends issues in order`() {
        val handle = SvgIssues()
        val issueA = SvgIssue(severity = Severity.Warning, message = "issue A", source = null)
        val issueB = SvgIssue(severity = Severity.Info, message = "issue B", source = null)

        handle.report(issue = issueA)
        handle.report(issue = issueB)

        assertEquals(
            expected = 2,
            actual = handle.issues.size,
            message = "expected 2 issues after two reports; got ${handle.issues}",
        )
        assertEquals(expected = issueA, actual = handle.issues[0], message = "first issue should be issueA")
        assertEquals(expected = issueB, actual = handle.issues[1], message = "second issue should be issueB")
    }

    // ------------------------------------------------------------------
    // T2 — clear empties the list
    // ------------------------------------------------------------------

    /**
     * Calling [SvgIssues.clear] after [SvgIssues.report] resets the list to
     * empty, leaving no stale issues for subsequent renders.
     */
    @Test
    fun `clear empties the list after reports`() {
        val handle = SvgIssues()
        handle.report(issue = SvgIssue(severity = Severity.Warning, message = "something", source = null))
        assertTrue(actual = handle.issues.isNotEmpty(), message = "pre-clear: list should not be empty")

        handle.clear()

        assertTrue(actual = handle.issues.isEmpty(), message = "post-clear: list should be empty; got ${handle.issues}")
    }

    // ------------------------------------------------------------------
    // T3 — issues reflects state after each mutation
    // ------------------------------------------------------------------

    /**
     * [SvgIssues.issues] reflects the live backing store: empty before any
     * report, grows with each report, empty again after clear.
     */
    @Test
    fun `issues reflects state after each mutation`() {
        val handle = SvgIssues()

        assertTrue(actual = handle.issues.isEmpty(), message = "initially empty")

        val w = SvgIssue(severity = Severity.Warning, message = "warn", source = null)
        handle.report(issue = w)
        assertEquals(expected = listOf(element = w), actual = handle.issues.toList(), message = "after one report: $w")

        handle.clear()
        assertTrue(actual = handle.issues.isEmpty(), message = "after clear: empty again")
    }

    // ------------------------------------------------------------------
    // T4 — render-to-handle bridge: forwarding a result's issues populates handle
    // ------------------------------------------------------------------

    /**
     * The render→handle bridge is a plain forward:
     * `RasterizeResult(...).issues.forEach(handle::report)` populates the
     * handle exactly. Proves that wiring `rasterize`'s issue list into
     * [SvgIssues] is a semantically trivial operation (no type coercion,
     * no loss). This is the composability guarantee that lets the
     * composition test rely on `onIssue = issues::report` being equivalent.
     *
     * Note: does not construct a `RasterizeResult` directly (that would
     * pull in `ImageBitmap` which requires Skiko) — instead exercises the
     * same forwarding pattern using a plain list, which is sufficient to
     * pin the contract.
     */
    @Test
    fun `forwarding a list of issues into the handle populates it correctly`() {
        val handle = SvgIssues()
        val incoming =
            listOf(
                SvgIssue(severity = Severity.Warning, message = "did not resolve: test://x", source = null),
                SvgIssue(severity = Severity.Warning, message = "did not resolve: test://y", source = null),
            )

        incoming.forEach { handle.report(issue = it) }

        assertEquals(
            expected = incoming,
            actual = handle.issues.toList(),
            message = "handle should hold all forwarded issues in order; got ${handle.issues}",
        )
    }
}
