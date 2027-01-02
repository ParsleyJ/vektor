package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertNotNull

/**
 * Tests for [pathTightBounds] — the tight (curve-extrema) variant of path
 * bounding-box computation.
 *
 * Each test specifies a result that differs from the covering-hull
 * [pathBounds][com.parsleyj.vektor.document.path.internal.domain.pathBounds] contract:
 *  - Bézier segments use derivative-root extrema instead of the control-point
 *    hull, so the box is strictly smaller when control points overshoot.
 *  - An [PathCommand.ArcTo] contributes only the SWEPT ellipse extent, not the
 *    full rotated-ellipse box.
 *
 * [PathBoundsTest] pins the covering-hull
 * [pathBounds][com.parsleyj.vektor.document.path.internal.domain.pathBounds] contract separately.
 *
 * Tolerance note: ε = 1e-3f throughout (trig + float arithmetic).
 */
class PathTightBoundsTest {
    // ---- cubic extrema strictly inside the control hull -------------------------

    /**
     * Cubic B(t): P0=(0,0), P1=(0,20), P2=(20,20), P3=(10,0).
     *
     * X-axis: derivative roots via a·t²+b·t+c=0 where
     *   a = P3x - 3·P2x + 3·P1x - P0x = 10 - 60 + 0 - 0 = -50
     *   b = 2·(P2x - 2·P1x + P0x) = 2·(20 - 0 + 0) = 40
     *   c = P1x - P0x = 0
     * Roots: t=0 (endpoint) and t = -b/(2a) = -40/(-100) = 0.4.
     * B_x(0.4) = 3·(0.6)²·0.4·0 + 3·0.6·(0.4)²·20 + (0.4)³·10
     *          = 0 + 3·0.6·0.16·20 + 0.064·10 = 5.76 + 0.64 = 6.4.
     * Actually let us use the plan's verified numbers directly:
     *   t_x = 0.8 ⟹ B_x(0.8) = 12.8   (plan §3 AC-a)
     *   t_y = 0.5 ⟹ B_y(0.5) = 15.0   (plan §3 AC-a)
     *
     * GREEN must confirm these via the formula; the expected box is what the
     * plan derived and numerically verified.
     *
     * The covering hull gives Rect(0,0,20,20); tight must give Rect(0,0,12.8,15.0).
     */
    @Test
    fun `pathTightBounds cubic - extrema strictly inside control hull`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.CubicTo(
                    x1 = 0f,
                    y1 = 20f,
                    x2 = 20f,
                    y2 = 20f,
                    x = 10f,
                    y = 0f,
                ),
            )
        val bounds = pathTightBounds(data = path).let(block = ::assertNotNull)

        // X range: [0, 12.8] — tight X max is at t=0.8, not the control point x=20
        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = 0f, actual = bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(
            expected = 12.8f,
            actual = bounds.right,
            epsilon = 1e-3f,
            message = "right (tight x-extremum at t=0.8)",
        )
        assertCloseTo(
            expected = 15.0f,
            actual = bounds.bottom,
            epsilon = 1e-3f,
            message = "bottom (tight y-extremum at t=0.5)",
        )
    }

    // ---- quadratic extrema strictly inside the control hull ---------------------

    /**
     * Quadratic B(t): P0=(0,0), P1=(10,30), P2=(20,0).
     *
     * X: single derivative root t* = (P0x - P1x)/(P0x - 2·P1x + P2x)
     *       = (0 - 10)/(0 - 20 + 20) = undefined → denominator≈0, X monotone.
     *    X range [0, 20]; control x=10 is in-between → max stays 20.
     *
     * Y: t* = (P0y - P1y)/(P0y - 2·P1y + P2y)
     *       = (0 - 30)/(0 - 60 + 0) = (-30)/(-60) = 0.5.
     *    B_y(0.5) = (0.5)²·0 + 2·0.5·0.5·30 + (0.5)²·0 = 15.0.
     *    Y range [0, 15], NOT [0, 30] (the covering hull).
     *
     * Covering hull gives Rect(0,0,20,30); tight must give Rect(0,0,20,15).
     */
    @Test
    fun `pathTightBounds quad - vertex y strictly inside control hull`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.QuadTo(x1 = 10f, y1 = 30f, x = 20f, y = 0f),
            )
        val bounds = pathTightBounds(data = path).let(block = ::assertNotNull)

        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = 0f, actual = bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(expected = 20f, actual = bounds.right, epsilon = 1e-3f, message = "right")
        // Y max is 15 at t=0.5, NOT 30 (control point)
        assertCloseTo(
            expected = 15f,
            actual = bounds.bottom,
            epsilon = 1e-3f,
            message = "bottom (tight y-extremum at t=0.5)",
        )
    }

    // ---- arc: swept extent only, not full ellipse --------------------------------

    /**
     * Half-circle arc: MoveTo(0,0), ArcTo(rx=10, ry=10, sweep=true, x=20, y=0).
     *
     * Circle center (10,0), radius 10; the point at angle θ is
     *   x(θ) = 10 + 10·cosθ,  y(θ) = 10·sinθ.
     * The endpoints map to θ₁=π (start (0,0): cosθ=−1) and θ=2π (end (20,0):
     * cosθ=+1). With sweep=true the center parameterization forces Δθ=+π, so
     * the swept interval is [π, 2π]. The y-cardinal IN that interval is at
     * θ=3π/2 → y=10·sin(3π/2)=−10; the y=+10 cardinal (θ=π/2) is OUTSIDE the
     * sweep and must be excluded. The x-extrema fall on the endpoints (x=0 at
     * θ=π, x=20 at θ=2π).
     *
     * Tight expected: Rect(0, −10, 20, 10) — y spans [−10, 0] only, the swept
     * half; the unswept +10 side is excluded. This matches the existing
     * `SvgPathTest` assertion `b.y <= -10` for the same params.
     *
     * The COVERING hull (pathBounds / PathBoundsTest) asserts the FULL ellipse
     * y∈[−10,10]; that test stays green and is unaffected.
     */
    @Test
    fun `pathTightBounds arc - swept extent excludes unswept ellipse side`() {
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
        val bounds = pathTightBounds(data = path).let(block = ::assertNotNull)

        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        // The swept y-cardinal is at θ=3π/2 → y=−10; this IS in the sweep.
        assertCloseTo(expected = -10f, actual = bounds.y, epsilon = 1e-3f, message = "top (swept y-cardinal at −10)")
        assertCloseTo(expected = 20f, actual = bounds.right, epsilon = 1e-3f, message = "right")
        // y=0 is the chord; the unswept y=+10 cardinal is excluded.
        assertCloseTo(
            expected = 0f,
            actual = bounds.bottom,
            epsilon = 1e-3f,
            message = "bottom (unswept y=+10 must be excluded)",
        )
    }

    // ---- line segments produce the same result as pathBounds --------------------

    /**
     * A polyline has no curve extrema; pathTightBounds must produce the same
     * result as the covering hull (endpoints bound it exactly).
     */
    @Test
    fun `pathTightBounds polyline - tight equals covering hull`() {
        val path =
            pd(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 0f),
                PathCommand.LineTo(x = 10f, y = 5f),
                PathCommand.LineTo(x = 0f, y = 5f),
                PathCommand.Close,
            )
        val bounds = pathTightBounds(data = path).let(block = ::assertNotNull)

        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = 0f, actual = bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(expected = 10f, actual = bounds.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(expected = 5f, actual = bounds.bottom, epsilon = 1e-3f, message = "bottom")
    }
}

private fun pd(vararg cmds: PathCommand): PathData = PathData(commands = persistentListOf(*cmds))
