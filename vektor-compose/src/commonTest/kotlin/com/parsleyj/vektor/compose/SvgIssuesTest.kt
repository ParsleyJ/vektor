package com.parsleyj.vektor.compose

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pure-logic tests for the [SvgIssues] handle — Issue #82 §3.2.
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
        val issueA = SvgIssue(Severity.Warning, "issue A", null)
        val issueB = SvgIssue(Severity.Info, "issue B", null)

        handle.report(issueA)
        handle.report(issueB)

        assertEquals(2, handle.issues.size, "expected 2 issues after two reports; got ${handle.issues}")
        assertEquals(issueA, handle.issues[0], "first issue should be issueA")
        assertEquals(issueB, handle.issues[1], "second issue should be issueB")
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
        handle.report(SvgIssue(Severity.Warning, "something", null))
        assertTrue(handle.issues.isNotEmpty(), "pre-clear: list should not be empty")

        handle.clear()

        assertTrue(handle.issues.isEmpty(), "post-clear: list should be empty; got ${handle.issues}")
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

        assertTrue(handle.issues.isEmpty(), "initially empty")

        val w = SvgIssue(Severity.Warning, "warn", null)
        handle.report(w)
        assertEquals(listOf(w), handle.issues.toList(), "after one report: $w")

        handle.clear()
        assertTrue(handle.issues.isEmpty(), "after clear: empty again")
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
                SvgIssue(Severity.Warning, "did not resolve: test://x", null),
                SvgIssue(Severity.Warning, "did not resolve: test://y", null),
            )

        incoming.forEach { handle.report(it) }

        assertEquals(
            incoming,
            handle.issues.toList(),
            "handle should hold all forwarded issues in order; got ${handle.issues}",
        )
    }
}
