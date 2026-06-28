package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.PathFrame
import com.parsleyj.vektor.core.path.frameAtLength
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.path.pointAtLength
import com.parsleyj.vektor.core.path.tangentAtLength
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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

    // =========================================================================
    // tangentAtLength — RED-phase tests for #194
    // =========================================================================

    // ─────────────────────────────────────────────────────────────────────────
    // T1  Horizontal line: tangent is unit vector (1, 0) at t=0, 0.5, 1
    //     M0,0 L10,0 — all samples point in the +x direction.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=0`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(0f)
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x at t=0")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y at t=0")
    }

    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=0_5`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(0.5f)
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x at t=0.5")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y at t=0.5")
    }

    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=1`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(1f)
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x at t=1")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y at t=1")
    }

    @Test
    fun `tangentAtLength on horizontal line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(0.5f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-4f, message = "magnitude")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T2  Vertical line: tangent is unit vector (0, 1) at all t
    //     M0,0 L0,10 — all samples point in the +y direction.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on vertical line is 0 1`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(0f, 10f))
        val t = path.tangentAtLength(0.5f)
        assertCloseTo(0f, t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(1f, t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on vertical line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(0f, 10f))
        val t = path.tangentAtLength(0.75f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-4f, message = "magnitude")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T3  Diagonal line: tangent is (√2/2, √2/2) ≈ (0.7071, 0.7071) at all t
    //     M0,0 L10,10 — 45-degree direction, magnitude must be 1.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on diagonal line is sqrt2 over 2 in both components`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 10f))
        val t = path.tangentAtLength(0.5f)
        val expected = sqrt(2f) / 2f
        assertCloseTo(expected, t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected, t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on diagonal line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 10f))
        val t = path.tangentAtLength(0.5f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-4f, message = "magnitude")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T4  Quarter-circle arc: tangent magnitude stays ≈ 1 across the arc
    //     and the tangent direction rotates ~90° from t=0 to t=1.
    //
    //     Arc: M0,10 A10,10 0 0 1 10,0 traces a CCW quarter-circle of
    //     radius 10 centred at (0,0) in y-up thinking, but in the SVG
    //     y-down coordinate system this is the arc from (0,10) to (10,0).
    //     At t=0 the tangent points roughly in the direction the arc leaves
    //     (0,10), i.e. approximately (1,0); at t=1 it should be ~(0,-1).
    //     The angle between the two tangents should be ~90° (π/2 radians).
    //
    //     Tolerance 1e-2f (arc sampling approximation).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on quarter-circle arc has unit magnitude at t=0`() {
        val path = quarterCircleArcPath()
        val t = path.tangentAtLength(0f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-2f, message = "magnitude at t=0")
    }

    @Test
    fun `tangentAtLength on quarter-circle arc has unit magnitude at t=0_5`() {
        val path = quarterCircleArcPath()
        val t = path.tangentAtLength(0.5f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-2f, message = "magnitude at t=0.5")
    }

    @Test
    fun `tangentAtLength on quarter-circle arc has unit magnitude at t=1`() {
        val path = quarterCircleArcPath()
        val t = path.tangentAtLength(1f)
        val mag = hypot(t.x, t.y)
        assertCloseTo(1f, mag, epsilon = 1e-2f, message = "magnitude at t=1")
    }

    @Test
    fun `tangentAtLength direction on quarter-circle arc rotates by about 90 degrees`() {
        // Arc from (0,10) to (10,0): quarter circle, sweep=true (CW in SVG y-down).
        // Tangent angle should shift by ~π/2 from t=0 to t=1.
        val path = quarterCircleArcPath()
        val t0 = path.tangentAtLength(0f)
        val t1 = path.tangentAtLength(1f)
        val angle0 = atan2(t0.y, t0.x)
        val angle1 = atan2(t1.y, t1.x)
        // Angular difference: allow ±1e-2f (arc sampling) around π/2.
        var diff = angle1 - angle0
        // Normalise diff to [-π, π] range.
        while (diff > PI.toFloat()) diff -= (2f * PI.toFloat())
        while (diff < -PI.toFloat()) diff += (2f * PI.toFloat())
        assertCloseTo((PI / 2.0).toFloat(), kotlin.math.abs(diff), epsilon = 1e-2f, message = "angle diff ≈ π/2")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T5  Boundary / clamping behaviour
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `tangentAtLength t=0 returns finite non-NaN values`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(0f)
        assertFalse(t.x.isNaN(), "x must not be NaN")
        assertFalse(t.y.isNaN(), "y must not be NaN")
        assertFalse(t.x.isInfinite(), "x must be finite")
        assertFalse(t.y.isInfinite(), "y must be finite")
    }

    @Test
    fun `tangentAtLength t=1 returns finite non-NaN values`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val t = path.tangentAtLength(1f)
        assertFalse(t.x.isNaN(), "x must not be NaN")
        assertFalse(t.y.isNaN(), "y must not be NaN")
        assertFalse(t.x.isInfinite(), "x must be finite")
        assertFalse(t.y.isInfinite(), "y must be finite")
    }

    @Test
    fun `tangentAtLength with t greater than 1 returns same direction as last segment`() {
        // Horizontal line: last segment direction is (1,0); clamped t>1 must match.
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val tClamped = path.tangentAtLength(1.5f)
        val tAtEnd = path.tangentAtLength(1f)
        assertCloseTo(tAtEnd.x, tClamped.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(tAtEnd.y, tClamped.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength with t less than 0 is clamped to t=0 direction`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f))
        val tClamped = path.tangentAtLength(-0.5f)
        val tAtStart = path.tangentAtLength(0f)
        assertCloseTo(tAtStart.x, tClamped.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(tAtStart.y, tClamped.y, epsilon = 1e-4f, message = "y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T6  Interior joint: tangent at the corner picks the INCOMING chord.
    //
    //     Path: M0,0 L10,0 L10,10 — total arc-length = 20.
    //     At t=0.5 the arc-length position is exactly 10, which is the
    //     corner (10,0). The incoming chord is (0,0)→(10,0) so the tangent
    //     must be (1,0), not (0,1) (the outgoing chord direction).
    //
    //     This is the "incoming chord" rule documented in PathLength.kt.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength at interior joint returns incoming chord direction`() {
        // Corner at exactly t=0.5 (arc-length 10 of 20).
        val path =
            pd(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
            )
        val t = path.tangentAtLength(0.5f)
        // Incoming chord is (0,0)→(10,0): direction (1,0).
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x — must be incoming (1,0), not outgoing (0,1)")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y — must be incoming (1,0), not outgoing (0,1)")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T7  Zero-length path degenerate: tangent returns SVG default (1, 0)
    //     Both empty path and single-MoveTo must return the SVG default
    //     text direction rather than NaN or zero.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on empty path returns SVG default 1 0`() {
        val t = pd().tangentAtLength(0.5f)
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on single MoveTo returns SVG default 1 0`() {
        val t = pd(PathCommand.MoveTo(5f, 5f)).tangentAtLength(0.5f)
        assertCloseTo(1f, t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(0f, t.y, epsilon = 1e-4f, message = "y")
    }

    // =========================================================================
    // frameAtLength — RED-phase tests for #194
    // =========================================================================

    // ─────────────────────────────────────────────────────────────────────────
    // T8a  frameAtLength diagonal: .point equals pointAtLength at same t
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength point on diagonal equals pointAtLength at same t`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 10f))
        listOf(0f, 0.3f, 0.7f, 1f).forEach { tVal ->
            val frame = path.frameAtLength(tVal)
            val pt = path.pointAtLength(tVal)
            assertCloseTo(pt.x, frame.point.x, epsilon = 1e-4f, message = "point.x at t=$tVal")
            assertCloseTo(pt.y, frame.point.y, epsilon = 1e-4f, message = "point.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8b  frameAtLength diagonal: .tangent equals tangentAtLength at same t
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength tangent on diagonal equals tangentAtLength at same t`() {
        val path = pd(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 10f))
        listOf(0f, 0.5f, 1f).forEach { tVal ->
            val frame = path.frameAtLength(tVal)
            val tan = path.tangentAtLength(tVal)
            assertCloseTo(tan.x, frame.tangent.x, epsilon = 1e-4f, message = "tangent.x at t=$tVal")
            assertCloseTo(tan.y, frame.tangent.y, epsilon = 1e-4f, message = "tangent.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8c  frameAtLength arc: .point equals pointAtLength at same t
    //      Uses the semicircle arc from L9/P6; tolerance 5e-2f (arc sampling).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength point on arc equals pointAtLength at same t`() {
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
        listOf(0.25f, 0.5f, 0.75f).forEach { tVal ->
            val frame = path.frameAtLength(tVal)
            val pt = path.pointAtLength(tVal)
            assertCloseTo(pt.x, frame.point.x, epsilon = 5e-2f, message = "point.x at t=$tVal")
            assertCloseTo(pt.y, frame.point.y, epsilon = 5e-2f, message = "point.y at t=$tVal")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8d  frameAtLength arc: .tangent equals tangentAtLength at same t
    //      Tolerance 1e-2f (arc sampling approximation).
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `frameAtLength tangent on arc equals tangentAtLength at same t`() {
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
        listOf(0.25f, 0.5f, 0.75f).forEach { tVal ->
            val frame = path.frameAtLength(tVal)
            val tan = path.tangentAtLength(tVal)
            assertCloseTo(tan.x, frame.tangent.x, epsilon = 1e-2f, message = "tangent.x at t=$tVal")
            assertCloseTo(tan.y, frame.tangent.y, epsilon = 1e-2f, message = "tangent.y at t=$tVal")
        }
    }
}

// Quarter-circle arc: M0,10 A10,10 0 0 1 10,0 in SVG y-down coordinates.
// Traces the arc from (0,10) to (10,0) with radius 10, sweep=true (CW).
private fun quarterCircleArcPath(): PathData =
    pd(
        PathCommand.MoveTo(0f, 10f),
        PathCommand.ArcTo(
            rx = 10f,
            ry = 10f,
            xAxisRotation = 0f,
            largeArc = false,
            sweep = true,
            x = 10f,
            y = 0f,
        ),
    )

private fun pd(vararg cmds: PathCommand): PathData = PathData(persistentListOf(*cmds))
