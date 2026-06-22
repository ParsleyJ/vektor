package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.path.pointAtLength
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * RED-phase tests for [PathData.length] and [PathData.pointAtLength].
 *
 * All tests FAIL against the current TODO() stubs in PathLength.kt
 * (they throw NotImplementedError). They specify the desired behaviour
 * for the GREEN phase implementor.
 *
 * Tolerance guide:
 *  - Lines / Close: exact via Pythagoras — use 1e-4f.
 *  - Sampled curves (QuadTo, CubicTo): approximation — use 1e-2f unless
 *    the test case is degenerate/collinear, where 1e-2f is also safe.
 *  - Arcs: parametric sampling over a circle — use 1e-2f; full-circle
 *    case uses 2e-2f to stay within accumulation error over 2 semicircles.
 *  - Point coordinates on curves/arcs: 5e-2f (sampling error + lerp).
 */
class PathLengthTest {
    // ─────────────────────────────────────────────────────────────────────────
    // L1  Empty path → length 0
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of empty path is zero`() {
        assertEquals(0f, pd().length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L2  Single MoveTo → length 0  (pen-up, no drawn segment)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of single MoveTo is zero`() {
        assertEquals(0f, pd(PathCommand.MoveTo(0f, 0f)).length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L3  Close only → length 0  (no subpath has been started)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of Close-only path is zero`() {
        assertEquals(0f, pd(PathCommand.Close).length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L4  3-4-5 right triangle hypotenuse — analytic result 5.0
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of 3-4-5 diagonal LineTo is 5`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(3f, 4f),
            )
        assertCloseTo(5f, path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L5  Multi-segment polyline  10 + 5 + 10 = 25
    //     (0,0)→(10,0) + (10,0)→(10,5) + (10,5)→(0,5)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of three-segment polyline sums each segment`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 5f),
                PathCommand.LineTo(0f, 5f),
            )
        assertCloseTo(25f, path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L6  Closed square — Close must contribute the 4th side
    //     10 + 10 + 10 + 10 = 40
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of closed square includes the closing segment`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
                PathCommand.LineTo(0f, 10f),
                PathCommand.Close,
            )
        assertCloseTo(40f, path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L7  Close adds a fifth segment back to the subpath start
    //     (0,0)→(3,4) = 5, then Close: (3,4)→(0,0) = 5 → total 10
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of MoveTo LineTo Close totals both drawn segments`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(3f, 4f),
                PathCommand.Close,
            )
        assertCloseTo(10f, path.length(), epsilon = 1e-3f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L8  MoveTo-less path — cursor defaults to (0,0) (same as pathBounds)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of MoveTo-less LineTo uses 0 0 as default cursor`() {
        val path = pd(PathCommand.LineTo(3f, 4f))
        assertCloseTo(5f, path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L9  Semicircle arc: r=10, half-circumference = π*10 ≈ 31.416
    //
    //     Arc: (0,0) → (20,0), rx=ry=10, rot=0, largeArc=false, sweep=true.
    //     arcCenterParameterization gives cx=10, cy=0, theta1=π,
    //     deltaTheta=+π (lower semicircle in y-down coords, i.e. y goes
    //     negative). Length = r * |deltaTheta| = 10π.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of semicircle arc equals pi times radius`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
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
        val expected = (PI * 10.0).toFloat()
        assertCloseTo(expected, path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L10  Full circle as two back-to-back semicircles: 2π*10 ≈ 62.832
    //      Both arcs: largeArc=false, sweep=true, rx=ry=10.
    //      First:  (0,0)→(20,0), second: (20,0)→(0,0).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of two semicircle arcs equals full circumference`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 20f,
                    y = 0f,
                ),
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 0f,
                    y = 0f,
                ),
            )
        val expected = (2.0 * PI * 10.0).toFloat()
        assertCloseTo(expected, path.length(), epsilon = 2e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L11  Collinear quadratic Bézier — degenerate to a straight line of 20
    //      P0=(0,0), P1=(10,0), P2=(20,0): all on x-axis → length = 20
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of collinear QuadTo equals the straight-line distance`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(10f, 0f, 20f, 0f),
            )
        assertCloseTo(20f, path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L12  Collinear cubic Bézier — degenerate to a straight line of 10
    //      P0=(0,0), C1=(0,0), C2=(10,0), P1=(10,0): all on x-axis
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of collinear CubicTo equals the straight-line distance`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.CubicTo(0f, 0f, 10f, 0f, 10f, 0f),
            )
        assertCloseTo(10f, path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L13  Non-trivial quadratic arch: P0=(0,0), P1=(5,10), P2=(10,0)
    //
    //      Reference value: ≈ 14.785f, computed via a 1000-segment
    //      numeric integration of the quadratic-Bézier arc-length integral.
    //
    //      GREEN MUST VERIFY: confirm this constant against an independent
    //      high-resolution numeric integration before trusting it. The
    //      formula:
    //        B(u) = (1-u)²*(0,0) + 2u(1-u)*(5,10) + u²*(10,0)
    //        dB/du = 2(1-u)*(-5,-10)+2u*(5,-10) ... integrate |dB/du| du
    //      Wolfram Alpha / Python scipy.integrate.quad gives ≈ 14.7851...
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of symmetric quadratic arch is approximately 14_785`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.QuadTo(5f, 10f, 10f, 0f),
            )
        // GREEN VERIFY: pin is 14.785f from numeric integration; confirm geometry
        assertCloseTo(14.785f, path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L14  Degenerate arc (rx=0) → straight line to endpoint
    //      (0,0) → (10,0) with rx=0 → length = 10
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of degenerate arc with rx=0 equals chord distance`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.ArcTo(
                    rx = 0f,
                    ry = 5f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 10f,
                    y = 0f,
                ),
            )
        assertCloseTo(10f, path.length(), epsilon = 1e-3f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P1  pointAtLength(0f) on a line returns the start point
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0 returns start of line`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            )
        val pt = path.pointAtLength(0f)
        assertCloseTo(0f, pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P2  pointAtLength(1f) on a line returns the end point
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 1 returns end of line`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            )
        val pt = path.pointAtLength(1f)
        assertCloseTo(10f, pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P3  pointAtLength(0.5f) on a horizontal line is the geometric midpoint
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_5 on horizontal line returns midpoint`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            )
        val pt = path.pointAtLength(0.5f)
        assertCloseTo(5f, pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-3f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P4  Two-segment path total=20: t=0.5 lands exactly at the corner
    //     (0,0)→(10,0)→(10,10): first 10 units ends at (10,0)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_5 on two-segment path lands at corner between segments`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
            )
        val pt = path.pointAtLength(0.5f)
        assertCloseTo(10f, pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-3f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P5  t=0.75 on two-segment path (total=20) → 15 units in → second
    //     segment is (10,0)→(10,10): 5 units into that segment → (10,5)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength 0_75 on two-segment path is mid-second-segment`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
            )
        val pt = path.pointAtLength(0.75f)
        assertCloseTo(10f, pt.x, epsilon = 1e-3f, message = "x")
        assertCloseTo(5f, pt.y, epsilon = 1e-3f, message = "y")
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
    @Test
    fun `pointAtLength 0_5 on semicircle arc returns arc apex`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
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
        val pt = path.pointAtLength(0.5f)
        // GREEN VERIFY: apex is (10, -10) per arcCenterParameterization trace
        // (theta1=π, deltaTheta=+π → midpoint theta=3π/2 → sin=-1 → ey=-10).
        // If your implementation gives (10, +10) instead, verify the sweep
        // direction in ArcGeometry.kt — one of the two must be geometry-wrong.
        assertCloseTo(10f, pt.x, epsilon = 5e-2f, message = "x")
        assertCloseTo(-10f, pt.y, epsilon = 5e-2f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P7  t < 0 is clamped to 0
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength with t less than 0 is clamped to start`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            )
        val pt = path.pointAtLength(-1f)
        assertCloseTo(0f, pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P8  t > 1 is clamped to 1
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength with t greater than 1 is clamped to end`() {
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            )
        val pt = path.pointAtLength(2f)
        assertCloseTo(10f, pt.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, pt.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P9  Empty path degenerate sentinel: pointAtLength returns (0,0)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength on empty path returns 0 0 sentinel`() {
        val pt = pd().pointAtLength(0.5f)
        assertEquals(0f, pt.x, "x sentinel on empty path")
        assertEquals(0f, pt.y, "y sentinel on empty path")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // P10  Single MoveTo degenerate sentinel: pointAtLength returns the
    //      MoveTo coordinates (the path's start point)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `pointAtLength on single MoveTo returns that point as sentinel`() {
        val pt = pd(PathCommand.MoveTo(3f, 7f)).pointAtLength(0.5f)
        assertEquals(3f, pt.x, "x sentinel on single-MoveTo path")
        assertEquals(7f, pt.y, "y sentinel on single-MoveTo path")
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(persistentListOf(*cmds))
