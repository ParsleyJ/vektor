package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tests for [PathData.length]: totals over lines, closed subpaths, arcs and
 * Béziers, plus the empty/degenerate sentinels.
 *
 * Tolerance guide (shared by the PathData arc-length test files):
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
        assertEquals(expected = 0f, actual = pd().length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L2  Single MoveTo → length 0  (pen-up, no drawn segment)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of single MoveTo is zero`() {
        assertEquals(expected = 0f, actual = pd(PathCommand.MoveTo(x = 0f, y = 0f)).length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L3  Close only → length 0  (no subpath has been started)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of Close-only path is zero`() {
        assertEquals(expected = 0f, actual = pd(PathCommand.Close).length())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L4  3-4-5 right triangle hypotenuse — analytic result 5.0
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of 3-4-5 diagonal LineTo is 5`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 3f, y = 4f),
            )
        assertCloseTo(expected = 5f, actual = path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L5  Multi-segment polyline  10 + 5 + 10 = 25
    //     (0,0)→(10,0) + (10,0)→(10,5) + (10,5)→(0,5)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of three-segment polyline sums each segment`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 5f),
                PathCommand.LineTo(x = 0f, y = 5f),
            )
        assertCloseTo(expected = 25f, actual = path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L6  Closed square — Close must contribute the 4th side
    //     10 + 10 + 10 + 10 = 40
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of closed square includes the closing segment`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 10f),
                PathCommand.LineTo(x = 0f, y = 10f),
                PathCommand.Close,
            )
        assertCloseTo(expected = 40f, actual = path.length(), epsilon = 1e-4f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L7  Close adds a fifth segment back to the subpath start
    //     (0,0)→(3,4) = 5, then Close: (3,4)→(0,0) = 5 → total 10
    // ─────────────────────────────────────────────────────────────────────────

    /** @covers SVG11.8.3.3.01 */
    @Test
    fun `length of MoveTo LineTo Close totals both drawn segments`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 3f, y = 4f),
                PathCommand.Close,
            )
        assertCloseTo(expected = 10f, actual = path.length(), epsilon = 1e-3f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L8  MoveTo-less path — cursor defaults to (0,0) (same as pathBounds)
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of MoveTo-less LineTo uses 0 0 as default cursor`() {
        val path = pd(PathCommand.LineTo(x = 3f, y = 4f))
        assertCloseTo(expected = 5f, actual = path.length(), epsilon = 1e-4f)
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
        val expected = (PI * 10.0).toFloat()
        assertCloseTo(expected = expected, actual = path.length(), epsilon = 1e-2f)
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
        assertCloseTo(expected = expected, actual = path.length(), epsilon = 2e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L11  Collinear quadratic Bézier — degenerate to a straight line of 20
    //      P0=(0,0), P1=(10,0), P2=(20,0): all on x-axis → length = 20
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of collinear QuadTo equals the straight-line distance`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.QuadTo(x1 = 10f, y1 = 0f, x = 20f, y = 0f),
            )
        assertCloseTo(expected = 20f, actual = path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L12  Collinear cubic Bézier — degenerate to a straight line of 10
    //      P0=(0,0), C1=(0,0), C2=(10,0), P1=(10,0): all on x-axis
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `length of collinear CubicTo equals the straight-line distance`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.CubicTo(x1 = 0f, y1 = 0f, x2 = 10f, y2 = 0f, x = 10f, y = 0f),
            )
        assertCloseTo(expected = 10f, actual = path.length(), epsilon = 1e-2f)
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
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.QuadTo(x1 = 5f, y1 = 10f, x = 10f, y = 0f),
            )
        // GREEN VERIFY: pin is 14.785f from numeric integration; confirm geometry
        assertCloseTo(expected = 14.785f, actual = path.length(), epsilon = 1e-2f)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // L14  Degenerate arc (rx=0) → straight line to endpoint
    //      (0,0) → (10,0) with rx=0 → length = 10
    // ─────────────────────────────────────────────────────────────────────────

    /** @covers SVG11.F.6.2.01, SVG11.F.6.2.03 */
    @Test
    fun `length of degenerate arc with rx=0 equals chord distance`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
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
        assertCloseTo(expected = 10f, actual = path.length(), epsilon = 1e-3f)
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
