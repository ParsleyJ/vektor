package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.document.path.pointAtLength
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tests for [PathData.pointAtLength]: interpolation along segments and arcs,
 * clamping outside [0, 1], and the empty/degenerate sentinels.
 *
 * Tolerance guide (shared by the PathData arc-length test files):
 *  - Lines / Close: exact via Pythagoras — use 1e-4f.
 *  - Sampled curves (QuadTo, CubicTo): approximation — use 1e-2f unless
 *    the test case is degenerate/collinear, where 1e-2f is also safe.
 *  - Arcs: parametric sampling over a circle — use 1e-2f; full-circle
 *    case uses 2e-2f to stay within accumulation error over 2 semicircles.
 *  - Point coordinates on curves/arcs: 5e-2f (sampling error + lerp).
 */
class PathPointAtLengthTest {
    // ─────────────────────────────────────────────────────────────────────────
    // P1  pointAtLength(0f) on a line returns the start point
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0 returns start of line`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
            )
        val pt = path.pointAtLength(t = 0f)
        assertCloseTo(expected = 0f, actual = pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P2  pointAtLength(1f) on a line returns the end point
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 1 returns end of line`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
            )
        val pt = path.pointAtLength(t = 1f)
        assertCloseTo(expected = 10f, actual = pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P3  pointAtLength(0.5f) on a horizontal line is the geometric midpoint
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_5 on horizontal line returns midpoint`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
            )
        val pt = path.pointAtLength(t = 0.5f)
        assertCloseTo(expected = 5f, actual = pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-3f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P4  Two-segment path total=20: t=0.5 lands exactly at the corner
    //     (0,0)→(10,0)→(10,10): first 10 units ends at (10,0)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_5 on two-segment path lands at corner between segments`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 10f),
            )
        val pt = path.pointAtLength(t = 0.5f)
        assertCloseTo(expected = 10f, actual = pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-3f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P5  t=0.75 on two-segment path (total=20) → 15 units in → second
    //     segment is (10,0)→(10,10): 5 units into that segment → (10,5)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_75 on two-segment path is mid-second-segment`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 10f),
            )
        val pt = path.pointAtLength(t = 0.75f)
        assertCloseTo(expected = 10f, actual = pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(expected = 5f, actual = pt.y, epsilon = 1e-3f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P6  pointAtLength(0.5f) on the semicircle arc (L9 path) — the apex
    //
    //     Geometry (from arcCenterParameterization mental trace):
    //       cx=10, cy=0, rx=ry=10, rot=0, theta1=π, deltaTheta=+π
    //       Midpoint at theta = π + π/2 = 3π/2:
    //         ex = 10 + 10*cos(3π/2) = 10 + 0 = 10
    //         ey =  0 + 10*sin(3π/2) = 0 + (-10) = -10
    //       => apex is (10, -10)
    //
    //     GREEN VERIFY: confirm the sweep direction and apex sign match the
    //     GREEN implementation's `E(θ)` evaluation. If y-axis points down
    //     in the target coordinate system the sign might flip — pin whichever
    //     value the geometry-correct implementation produces.
    //
    //     Note: tolerance is 5e-2f due to arc parametric sampling error.
    // ─────────────────────────────────────────────────────────────────────────

    /** @covers SVG11.8.3.8.02 */
    @Test
    fun `pointAtLength 0_5 on semicircle arc returns arc apex`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 20f,
                    y = 0f,
                ),
            )
        val pt = path.pointAtLength(t = 0.5f)
        // GREEN VERIFY: apex is (10, -10) per arcCenterParameterization trace
        // (theta1=π, deltaTheta=+π → midpoint theta=3π/2 → sin=-1 → ey=-10).
        // If your implementation gives (10, +10) instead, verify the sweep
        // direction in ArcGeometry.kt — one of the two must be geometry-wrong.
        assertCloseTo(expected = 10f, actual = pt.x, epsilon = 5e-2f, message = "x")
        assertCloseTo(expected = -10f, actual = pt.y, epsilon = 5e-2f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P7  t < 0 is clamped to 0
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength with t less than 0 is clamped to start`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
            )
        val pt = path.pointAtLength(t = -1f)
        assertCloseTo(expected = 0f, actual = pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P8  t > 1 is clamped to 1
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength with t greater than 1 is clamped to end`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
            )
        val pt = path.pointAtLength(t = 2f)
        assertCloseTo(expected = 10f, actual = pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P9  Empty path degenerate sentinel: pointAtLength returns (0,0)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength on empty path returns 0 0 sentinel`() {
        val pt = pd().pointAtLength(t = 0.5f)
        assertEquals(expected = 0f, actual = pt.x, message = "x sentinel on empty path")
        assertEquals(expected = 0f, actual = pt.y, message = "y sentinel on empty path")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P10  Single MoveTo degenerate sentinel: pointAtLength returns the
    //      MoveTo coordinates (the path's start point)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength on single MoveTo returns that point as sentinel`() {
        val pt = pd(PathCommand.MoveTo(x = 3f, y = 7f)).pointAtLength(t = 0.5f)
        assertEquals(expected = 3f, actual = pt.x, message = "x sentinel on single-MoveTo path")
        assertEquals(expected = 7f, actual = pt.y, message = "y sentinel on single-MoveTo path")
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
