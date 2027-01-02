package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.document.path.tangentAtLength
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * Tests for [PathData.tangentAtLength]: unit-tangent direction and magnitude
 * on lines and arcs, clamping, the incoming-chord rule at interior joints,
 * and the SVG-default (1, 0) sentinel on zero-length paths.
 *
 * Tolerance guide (shared by the PathData arc-length test files):
 *  - Lines / Close: exact via Pythagoras — use 1e-4f.
 *  - Sampled curves (QuadTo, CubicTo): approximation — use 1e-2f unless
 *    the test case is degenerate/collinear, where 1e-2f is also safe.
 *  - Arcs: parametric sampling over a circle — use 1e-2f; full-circle
 *    case uses 2e-2f to stay within accumulation error over 2 semicircles.
 *  - Point coordinates on curves/arcs: 5e-2f (sampling error + lerp).
 */
class PathTangentAtLengthTest {
    // ─────────────────────────────────────────────────────────────────────────
    // T1  Horizontal line: tangent is unit vector (1, 0) at t=0, 0.5, 1
    //     M0,0 L10,0 — all samples point in the +x direction.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=0`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 0f)
        assertCloseTo(expected = 1f, actual = t.x, epsilon = 1e-4f, message = "x at t=0")
        assertCloseTo(expected = 0f, actual = t.y, epsilon = 1e-4f, message = "y at t=0")
    }

    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=0_5`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 0.5f)
        assertCloseTo(expected = 1f, actual = t.x, epsilon = 1e-4f, message = "x at t=0.5")
        assertCloseTo(expected = 0f, actual = t.y, epsilon = 1e-4f, message = "y at t=0.5")
    }

    @Test
    fun `tangentAtLength on horizontal line is 1 0 at t=1`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 1f)
        assertCloseTo(expected = 1f, actual = t.x, epsilon = 1e-4f, message = "x at t=1")
        assertCloseTo(expected = 0f, actual = t.y, epsilon = 1e-4f, message = "y at t=1")
    }

    @Test
    fun `tangentAtLength on horizontal line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 0.5f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-4f, message = "magnitude")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T2  Vertical line: tangent is unit vector (0, 1) at all t
    //     M0,0 L0,10 — all samples point in the +y direction.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on vertical line is 0 1`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 0f, y = 10f))
        val t = path.tangentAtLength(t = 0.5f)
        assertCloseTo(expected = 0f, actual = t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 1f, actual = t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on vertical line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 0f, y = 10f))
        val t = path.tangentAtLength(t = 0.75f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-4f, message = "magnitude")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T3  Diagonal line: tangent is (√2/2, √2/2) ≈ (0.7071, 0.7071) at all t
    //     M0,0 L10,10 — 45-degree direction, magnitude must be 1.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on diagonal line is sqrt2 over 2 in both components`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 10f))
        val t = path.tangentAtLength(t = 0.5f)
        val expected = sqrt(x = 2f) / 2f
        assertCloseTo(expected = expected, actual = t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = expected, actual = t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on diagonal line has unit magnitude`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 10f))
        val t = path.tangentAtLength(t = 0.5f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-4f, message = "magnitude")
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
        val t = path.tangentAtLength(t = 0f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-2f, message = "magnitude at t=0")
    }

    @Test
    fun `tangentAtLength on quarter-circle arc has unit magnitude at t=0_5`() {
        val path = quarterCircleArcPath()
        val t = path.tangentAtLength(t = 0.5f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-2f, message = "magnitude at t=0.5")
    }

    @Test
    fun `tangentAtLength on quarter-circle arc has unit magnitude at t=1`() {
        val path = quarterCircleArcPath()
        val t = path.tangentAtLength(t = 1f)
        val mag = hypot(x = t.x, y = t.y)
        assertCloseTo(expected = 1f, actual = mag, epsilon = 1e-2f, message = "magnitude at t=1")
    }

    @Test
    fun `tangentAtLength direction on quarter-circle arc rotates by about 90 degrees`() {
        // Arc from (0,10) to (10,0): quarter circle, sweep=true (CW in SVG y-down).
        // Tangent angle should shift by ~π/2 from t=0 to t=1.
        val path = quarterCircleArcPath()
        val t0 = path.tangentAtLength(t = 0f)
        val t1 = path.tangentAtLength(t = 1f)
        val angle0 = atan2(y = t0.y, x = t0.x)
        val angle1 = atan2(y = t1.y, x = t1.x)
        // Angular difference: allow ±1e-2f (arc sampling) around π/2.
        var diff = angle1 - angle0
        // Normalise diff to [-π, π] range.
        while (diff > PI.toFloat()) {
            diff -= (2f * PI.toFloat())
        }
        while (diff < -PI.toFloat()) {
            diff += (2f * PI.toFloat())
        }
        assertCloseTo(
            expected = (PI / 2.0).toFloat(),
            actual = kotlin.math.abs(x = diff),
            epsilon = 1e-2f,
            message = "angle diff ≈ π/2",
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T5  Boundary / clamping behaviour
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `tangentAtLength t=0 returns finite non-NaN values`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 0f)
        assertFalse(actual = t.x.isNaN(), message = "x must not be NaN")
        assertFalse(actual = t.y.isNaN(), message = "y must not be NaN")
        assertFalse(actual = t.x.isInfinite(), message = "x must be finite")
        assertFalse(actual = t.y.isInfinite(), message = "y must be finite")
    }

    @Test
    fun `tangentAtLength t=1 returns finite non-NaN values`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val t = path.tangentAtLength(t = 1f)
        assertFalse(actual = t.x.isNaN(), message = "x must not be NaN")
        assertFalse(actual = t.y.isNaN(), message = "y must not be NaN")
        assertFalse(actual = t.x.isInfinite(), message = "x must be finite")
        assertFalse(actual = t.y.isInfinite(), message = "y must be finite")
    }

    @Test
    fun `tangentAtLength with t greater than 1 returns same direction as last segment`() {
        // Horizontal line: last segment direction is (1,0); clamped t>1 must match.
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val tClamped = path.tangentAtLength(t = 1.5f)
        val tAtEnd = path.tangentAtLength(t = 1f)
        assertCloseTo(expected = tAtEnd.x, actual = tClamped.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = tAtEnd.y, actual = tClamped.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength with t less than 0 is clamped to t=0 direction`() {
        val path = pd(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f))
        val tClamped = path.tangentAtLength(t = -0.5f)
        val tAtStart = path.tangentAtLength(t = 0f)
        assertCloseTo(expected = tAtStart.x, actual = tClamped.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = tAtStart.y, actual = tClamped.y, epsilon = 1e-4f, message = "y")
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
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 10f),
            )
        val t = path.tangentAtLength(t = 0.5f)
        // Incoming chord is (0,0)→(10,0): direction (1,0).
        assertCloseTo(
            expected = 1f,
            actual = t.x,
            epsilon = 1e-4f,
            message = "x — must be incoming (1,0), not outgoing (0,1)",
        )
        assertCloseTo(
            expected = 0f,
            actual = t.y,
            epsilon = 1e-4f,
            message = "y — must be incoming (1,0), not outgoing (0,1)",
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T7  Zero-length path degenerate: tangent returns SVG default (1, 0)
    //     Both empty path and single-MoveTo must return the SVG default
    //     text direction rather than NaN or zero.
    // ─────────────────────────────────────────────────────────────────────────
    @Test
    fun `tangentAtLength on empty path returns SVG default 1 0`() {
        val t = pd().tangentAtLength(t = 0.5f)
        assertCloseTo(expected = 1f, actual = t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = t.y, epsilon = 1e-4f, message = "y")
    }

    @Test
    fun `tangentAtLength on single MoveTo returns SVG default 1 0`() {
        val t = pd(PathCommand.MoveTo(x = 5f, y = 5f)).tangentAtLength(t = 0.5f)
        assertCloseTo(expected = 1f, actual = t.x, epsilon = 1e-4f, message = "x")
        assertCloseTo(expected = 0f, actual = t.y, epsilon = 1e-4f, message = "y")
    }
}

// Quarter-circle arc: M0,10 A10,10 0 0 1 10,0 in SVG y-down coordinates.
// Traces the arc from (0,10) to (10,0) with radius 10, sweep=true (CW).
private fun quarterCircleArcPath(): PathData =
    pd(
        PathCommand.MoveTo(x = 0f, y = 10f),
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

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
