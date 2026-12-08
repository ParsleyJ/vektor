package com.parsleyj.vektor.core.path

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
        val cubics = arcToCubics(x0, y0, arc)
        assertTrue(cubics.isNotEmpty(), "expected cubic segments")
        var px = x0
        var py = y0
        val tolerance = TOLERANCE_RATIO * r
        for (cubic in cubics) {
            val seg = Cubic(px, py, cubic)
            for (k in 0..SAMPLES) {
                val point = seg.at(k / SAMPLES.toFloat())
                val sx = point.first
                val sy = point.second
                val radial = sqrt((sx - cx) * (sx - cx) + (sy - cy) * (sy - cy))
                assertTrue(
                    abs(radial - r) <= tolerance,
                    "sample $k of $cubic strays ${abs(radial - r)} from the circle (tolerance $tolerance)",
                )
            }
            px = cubic.x
            py = cubic.y
        }
        val last = cubics.last()
        assertTrue(
            last.x == arc.x && last.y == arc.y,
            "chain must land exactly on the authored endpoint; got (${last.x}, ${last.y})",
        )
        return cubics
    }

    @Test
    fun `quarter circle emits one faithful cubic`() {
        // (10,0) → (0,10) on the unit-10 circle at the origin, sweeping
        // through (≈7.07, ≈7.07).
        val cubics =
            assertCircularFidelity(
                x0 = 10f,
                y0 = 0f,
                arc = PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 0f, y = 10f),
                cx = 0f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(cubics.size == 1, "quarter turn fits one segment; got ${cubics.size}")
    }

    @Test
    fun `half circle splits into two faithful cubics`() {
        val cubics =
            assertCircularFidelity(
                x0 = 0f,
                y0 = 0f,
                arc = PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 20f, y = 0f),
                cx = 10f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(cubics.size == 2, "half turn needs two segments; got ${cubics.size}")
    }

    @Test
    fun `large-arc sweep covers three quarters faithfully`() {
        // (10,0) → (0,10), large arc: 270° the long way round.
        val cubics =
            assertCircularFidelity(
                x0 = 10f,
                y0 = 0f,
                arc = PathCommand.ArcTo(10f, 10f, 0f, largeArc = true, sweep = false, x = 0f, y = 10f),
                cx = 0f,
                cy = 0f,
                r = 10f,
            )
        assertTrue(cubics.size == 3, "270° needs three segments; got ${cubics.size}")
    }

    @Test
    fun `full circle from two half arcs is faithful`() {
        assertCircularFidelity(
            x0 = 0f,
            y0 = 0f,
            arc = PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 20f, y = 0f),
            cx = 10f,
            cy = 0f,
            r = 10f,
        )
        assertCircularFidelity(
            x0 = 20f,
            y0 = 0f,
            arc = PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 0f, y = 0f),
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
                0f,
                0f,
                PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 20f, y = 0f),
            )
        val down =
            arcToCubics(
                0f,
                0f,
                PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = false, x = 20f, y = 0f),
            )
        val upMid = Cubic(0f, 0f, up.first()).at(1f)
        val downMid = Cubic(0f, 0f, down.first()).at(1f)
        assertTrue(
            upMid.second * downMid.second < 0f,
            "sweep variants must bulge to opposite sides; got $upMid vs $downMid",
        )
    }

    @Test
    fun `rotated ellipse arc stays on the rotated ellipse`() {
        // Ellipse rx=20, ry=10 rotated 30°: verify samples satisfy the
        // rotated implicit equation within tolerance.
        val phi = (30.0 * PI / 180.0).toFloat()
        val arc = PathCommand.ArcTo(20f, 10f, phi, largeArc = false, sweep = true, x = 25f, y = 5f)
        val cubics = arcToCubics(0f, 0f, arc)
        assertTrue(cubics.isNotEmpty())
        // Recover the center from the same parameterization the emitter
        // uses, then check the implicit ellipse equation at samples.
        val center =
            arcCenterParameterization(0f, 0f, arc)
        assertTrue(center != null, "legal arc must parameterize")
        var px = 0f
        var py = 0f
        for (cubic in cubics) {
            val seg = Cubic(px, py, cubic)
            for (k in 0..SAMPLES) {
                val point = seg.at(k / SAMPLES.toFloat())
                val sx = point.first
                val sy = point.second
                // Untranslate, unrotate, normalize by radii: must sit on
                // the unit circle.
                val dx = sx - center.cx
                val dy = sy - center.cy
                val lx = (cos(phi) * dx + sin(phi) * dy) / center.rx
                val ly = (-sin(phi) * dx + cos(phi) * dy) / center.ry
                val norm = sqrt(lx * lx + ly * ly)
                assertTrue(
                    abs(norm - 1f) <= TOLERANCE_RATIO * 4f,
                    "sample off the rotated ellipse: |$norm - 1|",
                )
            }
            px = cubic.x
            py = cubic.y
        }
    }

    @Test
    fun `degenerate radii emit no cubics`() {
        assertTrue(
            arcToCubics(0f, 0f, PathCommand.ArcTo(0f, 10f, 0f, largeArc = false, sweep = true, x = 20f, y = 5f)).isEmpty(),
            "zero radius lowers to a straight line (no cubics)",
        )
        assertTrue(
            arcToCubics(5f, 5f, PathCommand.ArcTo(10f, 10f, 0f, largeArc = false, sweep = true, x = 5f, y = 5f)).isEmpty(),
            "coincident endpoints draw nothing",
        )
    }

    private companion object {
        const val SAMPLES = 64
        const val TOLERANCE_RATIO = 1e-3f
    }
}
