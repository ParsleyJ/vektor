package com.parsleyj.vektor.document.path

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Geometric-fidelity contract for [arcToCubics]: sampling each emitted
 * cubic densely, every sample must lie within [TOLERANCE_RATIO] of the
 * true ellipse, and the chain must start/end exactly on the arc's
 * endpoints. The quarter-turn split bounds the theoretical radial
 * error at ≈ 2.7e-4 · r; the tolerance leaves float headroom.
 */
class ArcToCubicTest {
    private data class Cubic(
        val x0: Float,
        val y0: Float,
        val c: PathCommand.CubicTo,
    ) {
        fun at(t: Float): Pair<Float, Float> {
            val u = 1f - t
            val x = u * u * u * x0 + 3f * u * u * t * c.x1 + 3f * u * t * t * c.x2 + t * t * t * c.x
            val y = u * u * u * y0 + 3f * u * u * t * c.y1 + 3f * u * t * t * c.y2 + t * t * t * c.y
            return x to y
        }
    }

    @Test
    fun `quarter circle emits one faithful cubic`() {
        // (10,0) → (0,10) on the unit-10 circle at the origin, sweeping
        // through (≈7.07, ≈7.07).
        val cubics =
            assertCircularFidelity(
                x0 = 10f,
                y0 = 0f,
                arc =
                    PathCommand.ArcTo(
                        rx = 10f,
                        ry = 10f,
                        xAxisRotation = 0f,
                        largeArc = false,
                        sweep = true,
                        x = 0f,
                        y = 10f,
                    ),
                cx = 0f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(actual = cubics.size == 1, message = "quarter turn fits one segment; got ${cubics.size}")
    }

    @Test
    fun `half circle splits into two faithful cubics`() {
        val cubics =
            assertCircularFidelity(
                x0 = 0f,
                y0 = 0f,
                arc =
                    PathCommand.ArcTo(
                        rx = 10f,
                        ry = 10f,
                        xAxisRotation = 0f,
                        largeArc = false,
                        sweep = true,
                        x = 20f,
                        y = 0f,
                    ),
                cx = 10f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(actual = cubics.size == 2, message = "half turn needs two segments; got ${cubics.size}")
    }

    @Test
    fun `large-arc sweep covers three quarters faithfully`() {
        // (10,0) → (0,10), large arc: 270° the long way round.
        val cubics =
            assertCircularFidelity(
                x0 = 10f,
                y0 = 0f,
                arc =
                    PathCommand.ArcTo(
                        rx = 10f,
                        ry = 10f,
                        xAxisRotation = 0f,
                        largeArc = true,
                        sweep = false,
                        x = 0f,
                        y = 10f,
                    ),
                cx = 0f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(actual = cubics.size == 3, message = "270° needs three segments; got ${cubics.size}")
    }

    @Test
    fun `full circle from two half arcs is faithful`() {
        assertCircularFidelity(
            x0 = 0f,
            y0 = 0f,
            arc =
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 20f,
                    y = 0f,
                ),
            cx = 10f,
            cy = 0f,
            r = 10f,
        )
        assertCircularFidelity(
            x0 = 20f,
            y0 = 0f,
            arc =
                PathCommand.ArcTo(
                    rx = 10f,
                    ry = 10f,
                    xAxisRotation = 0f,
                    largeArc = false,
                    sweep = true,
                    x = 0f,
                    y = 0f,
                ),
            cx = 10f,
            cy = 0f,
            r = 10f,
        )
    }

    @Test
    fun `sweep flag flips the side of the arc`() {
        // Same endpoints; sweep=true bulges through y>0... in SVG's
        // y-down frame sweep=1 is the clockwise side. Assert midpoints
        // land on opposite sides of the chord.
        val up =
            arcToCubics(
                x0 = 0f,
                y0 = 0f,
                arc =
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
        val down =
            arcToCubics(
                x0 = 0f,
                y0 = 0f,
                arc =
                    PathCommand.ArcTo(
                        rx = 10f,
                        ry = 10f,
                        xAxisRotation = 0f,
                        largeArc = false,
                        sweep = false,
                        x = 20f,
                        y = 0f,
                    ),
            )
        val upMid = Cubic(x0 = 0f, y0 = 0f, c = up.first()).at(t = 1f)
        val downMid = Cubic(x0 = 0f, y0 = 0f, c = down.first()).at(t = 1f)
        assertTrue(
            actual = upMid.second * downMid.second < 0f,
            message = "sweep variants must bulge to opposite sides; got $upMid vs $downMid",
        )
    }

    @Test
    fun `rotated ellipse arc stays on the rotated ellipse`() {
        // Ellipse rx=20, ry=10 rotated 30°: verify samples satisfy the
        // rotated implicit equation within tolerance.
        val phi = (30.0 * PI / 180.0).toFloat()
        val arc =
            PathCommand.ArcTo(
                rx = 20f,
                ry = 10f,
                xAxisRotation = phi,
                largeArc = false,
                sweep = true,
                x = 25f,
                y = 5f,
            )
        val cubics = arcToCubics(x0 = 0f, y0 = 0f, arc = arc)
        assertTrue(actual = cubics.isNotEmpty())
        // Recover the center from the same parameterization the emitter
        // uses, then check the implicit ellipse equation at samples.
        val center =
            arcCenterParameterization(x0 = 0f, y0 = 0f, arc = arc)
        assertTrue(actual = center != null, message = "legal arc must parameterize")
        var px = 0f
        var py = 0f
        for (cubic in cubics) {
            val seg = Cubic(x0 = px, y0 = py, c = cubic)
            for (k in 0..SAMPLES) {
                val point = seg.at(t = k / SAMPLES.toFloat())
                val sx = point.first
                val sy = point.second
                // Untranslate, unrotate, normalize by radii: must sit on
                // the unit circle.
                val dx = sx - center.cx
                val dy = sy - center.cy
                val lx = (cos(x = phi) * dx + sin(x = phi) * dy) / center.rx
                val ly = (-sin(x = phi) * dx + cos(x = phi) * dy) / center.ry
                val norm = sqrt(x = lx * lx + ly * ly)
                assertTrue(
                    actual = abs(x = norm - 1f) <= TOLERANCE_RATIO * 4f,
                    message = "sample off the rotated ellipse: |$norm - 1|",
                )
            }
            px = cubic.x
            py = cubic.y
        }
    }

    @Test
    fun `degenerate radii emit no cubics`() {
        assertTrue(
            actual =
                arcToCubics(
                    x0 = 0f,
                    y0 = 0f,
                    arc =
                        PathCommand.ArcTo(
                            rx = 0f,
                            ry = 10f,
                            xAxisRotation = 0f,
                            largeArc = false,
                            sweep = true,
                            x = 20f,
                            y = 5f,
                        ),
                ).isEmpty(),
            message = "zero radius lowers to a straight line (no cubics)",
        )
        assertTrue(
            actual =
                arcToCubics(
                    x0 = 5f,
                    y0 = 5f,
                    arc =
                        PathCommand.ArcTo(
                            rx = 10f,
                            ry = 10f,
                            xAxisRotation = 0f,
                            largeArc = false,
                            sweep = true,
                            x = 5f,
                            y = 5f,
                        ),
                ).isEmpty(),
            message = "coincident endpoints draw nothing",
        )
    }

    /**
     * Assert every dense sample of the cubic chain for [arc] (starting
     * at ([x0], [y0])) lies on the circle of radius [r] centered at
     * ([cx], [cy]) within tolerance, and report the segment count.
     */
    private fun assertCircularFidelity(
        x0: Float,
        y0: Float,
        arc: PathCommand.ArcTo,
        cx: Float,
        cy: Float,
        r: Float,
    ): List<PathCommand.CubicTo> {
        val cubics = arcToCubics(x0 = x0, y0 = y0, arc = arc)
        assertTrue(actual = cubics.isNotEmpty(), message = "expected cubic segments")
        var px = x0
        var py = y0
        val tolerance = TOLERANCE_RATIO * r
        for (cubic in cubics) {
            val seg = Cubic(x0 = px, y0 = py, c = cubic)
            for (k in 0..SAMPLES) {
                val point = seg.at(t = k / SAMPLES.toFloat())
                val sx = point.first
                val sy = point.second
                val radial = sqrt(x = (sx - cx) * (sx - cx) + (sy - cy) * (sy - cy))
                assertTrue(
                    actual = abs(x = radial - r) <= tolerance,
                    message = "sample $k of $cubic strays ${abs(
                        x = radial - r,
                    )} from the circle (tolerance $tolerance)",
                )
            }
            px = cubic.x
            py = cubic.y
        }
        val last = cubics.last()
        assertTrue(
            actual = last.x == arc.x && last.y == arc.y,
            message = "chain must land exactly on the authored endpoint; got (${last.x}, ${last.y})",
        )
        return cubics
    }

    private companion object {
        const val SAMPLES = 64
        const val TOLERANCE_RATIO = 1e-3f
    }
}
