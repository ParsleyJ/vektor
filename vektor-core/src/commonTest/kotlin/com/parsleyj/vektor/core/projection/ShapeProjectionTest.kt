package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.ellipse
import com.parsleyj.vektor.build.line
import com.parsleyj.vektor.build.metadata
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.polygon
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.testutil.assertCloseTo
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Projection contracts for the basic shapes: each shape
 * lowers to one [PathLike] with a documented command sequence,
 * node-local bounds, and the `style.fill ?: initial-black` paint
 * resolution; degenerate geometry and a11y nodes project to nothing.
 */
class ShapeProjectionTest {
    private val pg = BasicShapesProjectGeometry()
    private val k = BasicShapesProjectGeometry.KAPPA

    private fun projectSingle(block: context(ContainerScope) () -> Unit): PathLike {
        val doc = Build.document { svg(viewBox = null) { block() } }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        assertEquals(1, root.children.size, "expected exactly one projected leaf")
        return root.children[0] as? PathLike ?: fail("child should be a PathLike")
    }

    private fun projectNothing(block: context(ContainerScope) () -> Unit) {
        val doc = Build.document { svg(viewBox = null) { block() } }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        assertEquals(0, root.children.size, "expected no projected leaves")
    }

    // ---- rect -----------------------------------------------------------

    /** @covers SVG11.9.2.09 */
    @Test
    fun `sharp rect projects to a 4-corner closed path`() {
        val leaf = projectSingle { rect(x = 10f, y = 20f, width = 100f, height = 50f) }
        val c = leaf.path.commands
        assertEquals(5, c.size)
        assertEquals(PathCommand.MoveTo(10f, 20f), c[0])
        assertEquals(PathCommand.LineTo(110f, 20f), c[1])
        assertEquals(PathCommand.LineTo(110f, 70f), c[2])
        assertEquals(PathCommand.LineTo(10f, 70f), c[3])
        assertEquals(PathCommand.Close, c[4])
        assertEquals(Rect(10f, 20f, 100f, 50f), leaf.bounds)
    }

    @Test
    fun `rounded rect projects to 4 lines and 4 corner cubics`() {
        val leaf =
            projectSingle {
                rect(x = 0f, y = 0f, width = 100f, height = 60f, rx = 10f, ry = 20f)
            }
        val c = leaf.path.commands
        assertEquals(10, c.size)
        // Clockwise from the end of the top-left corner arc.
        assertEquals(PathCommand.MoveTo(10f, 0f), c[0])
        assertEquals(PathCommand.LineTo(90f, 0f), c[1])
        // Top-right corner: ends at (100, 20); controls sit KAPPA-scaled
        // along the tangents.
        val topRight = assertIs<PathCommand.CubicTo>(c[2])
        assertCloseTo(90f + k * 10f, topRight.x1)
        assertCloseTo(0f, topRight.y1)
        assertCloseTo(100f, topRight.x2)
        assertCloseTo(20f - k * 20f, topRight.y2)
        assertCloseTo(100f, topRight.x)
        assertCloseTo(20f, topRight.y)
        assertEquals(PathCommand.LineTo(100f, 40f), c[3])
        val bottomRight = assertIs<PathCommand.CubicTo>(c[4])
        assertCloseTo(90f, bottomRight.x)
        assertCloseTo(60f, bottomRight.y)
        assertEquals(PathCommand.LineTo(10f, 60f), c[5])
        val bottomLeft = assertIs<PathCommand.CubicTo>(c[6])
        assertCloseTo(0f, bottomLeft.x)
        assertCloseTo(40f, bottomLeft.y)
        assertEquals(PathCommand.LineTo(0f, 20f), c[7])
        val topLeft = assertIs<PathCommand.CubicTo>(c[8])
        assertCloseTo(10f, topLeft.x)
        assertCloseTo(0f, topLeft.y)
        assertEquals(PathCommand.Close, c[9])
        assertEquals(Rect(0f, 0f, 100f, 60f), leaf.bounds)
    }

    /** @covers SVG11.9.2.07, SVG11.9.2.08 */
    @Test
    fun `rect rx auto mirrors ry and vice versa`() {
        val fromRy = projectSingle { rect(x = 0f, y = 0f, width = 100f, height = 100f, ry = 8f) }
        assertEquals(PathCommand.MoveTo(8f, 0f), fromRy.path.commands[0])

        val fromRx = projectSingle { rect(x = 0f, y = 0f, width = 100f, height = 100f, rx = 8f) }
        assertEquals(PathCommand.MoveTo(8f, 0f), fromRx.path.commands[0])
        // Mirrored ry shows in the top-right arc end point (y = ry).
        val corner = assertIs<PathCommand.CubicTo>(fromRx.path.commands[2])
        assertCloseTo(8f, corner.y)
    }

    /** @covers SVG11.9.2.10, SVG11.9.2.11 */
    @Test
    fun `rect corner radii clamp to half width and half height`() {
        val leaf =
            projectSingle {
                rect(x = 0f, y = 0f, width = 100f, height = 40f, rx = 80f, ry = 30f)
            }
        // rx clamps to 50, ry clamps to 20.
        assertEquals(PathCommand.MoveTo(50f, 0f), leaf.path.commands[0])
        val corner = assertIs<PathCommand.CubicTo>(leaf.path.commands[2])
        assertCloseTo(100f, corner.x)
        assertCloseTo(20f, corner.y)
    }

    @Test
    fun `rect with zero or negative rx stays sharp negative treated as auto`() {
        val zero = projectSingle { rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = 0f) }
        assertEquals(5, zero.path.commands.size)

        // Negative radius is invalid → treated as auto; with the other
        // radius also absent, auto resolves to sharp corners.
        val negative = projectSingle { rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = -5f) }
        assertEquals(5, negative.path.commands.size)

        // Negative rx with a valid ry mirrors ry like auto does.
        val mirrored =
            projectSingle {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = -5f, ry = 2f)
            }
        assertEquals(PathCommand.MoveTo(2f, 0f), mirrored.path.commands[0])
    }

    /** @covers SVG11.9.2.02, SVG11.9.2.04 */
    @Test
    fun `rect with non-positive width or height projects to nothing`() {
        projectNothing { rect(x = 0f, y = 0f, width = 0f, height = 10f) }
        projectNothing { rect(x = 0f, y = 0f, width = 10f, height = -1f) }
    }

    // ---- ellipse --------------------------------------------------------

    @Test
    fun `ellipse projects to the 4-cubic approximation`() {
        val leaf = projectSingle { ellipse(cx = 50f, cy = 40f, rx = 20f, ry = 10f) }
        val c = leaf.path.commands
        assertEquals(6, c.size)
        assertEquals(PathCommand.MoveTo(70f, 40f), c[0])
        val q1 = assertIs<PathCommand.CubicTo>(c[1])
        // First quadrant cubic: controls KAPPA-scaled per-axis, ends at
        // the bottom of the ellipse.
        assertCloseTo(70f, q1.x1)
        assertCloseTo(40f + k * 10f, q1.y1)
        assertCloseTo(50f + k * 20f, q1.x2)
        assertCloseTo(50f, q1.y2)
        assertCloseTo(50f, q1.x)
        assertCloseTo(50f, q1.y)
        val q2 = assertIs<PathCommand.CubicTo>(c[2])
        assertCloseTo(30f, q2.x)
        assertCloseTo(40f, q2.y)
        val q3 = assertIs<PathCommand.CubicTo>(c[3])
        assertCloseTo(50f, q3.x)
        assertCloseTo(30f, q3.y)
        val q4 = assertIs<PathCommand.CubicTo>(c[4])
        assertCloseTo(70f, q4.x)
        assertCloseTo(40f, q4.y)
        assertTrue(c[5] is PathCommand.Close)
        assertEquals(Rect(30f, 30f, 40f, 20f), leaf.bounds)
    }

    /** @covers SVG11.9.4.03, SVG11.9.4.04 */
    @Test
    fun `ellipse with zero radius projects to nothing`() {
        // rx = 0 → no ellipse, per SVG2 (zero is invalid, not auto-mirrored).
        projectNothing { ellipse(cx = 0f, cy = 0f, rx = 0f, ry = 10f) }
        projectNothing { ellipse(cx = 0f, cy = 0f, rx = 10f, ry = 0f) }
    }

    // ---- ellipse SVG2 negative-radius auto-mirroring ----------------------

    /**
     * SVG2 §10.4: a negative radius value is invalid. When one radius is
     * negative and the other is positive, the negative one is replaced by
     * the absolute value of the other (auto-mirroring). The resulting
     * ellipse is a circle whose radius equals the valid axis.
     *
     * resvg fixture negative-rx-attribute.svg: `rx="-80" ry="80"` →
     * mirrored effective radii rx=80, ry=80.
     * resvg fixture negative-ry-attribute.svg: `rx="80" ry="-80"` →
     * mirrored effective radii rx=80, ry=80.
     */
    @Test
    fun `ellipse with negative rx mirrors ry to produce a circle`() {
        // negative-rx-attribute.svg: cx=100 cy=100 rx=-80 ry=80
        // Expected: renders as circle with both radii = 80.
        val leaf = projectSingle { ellipse(cx = 100f, cy = 100f, rx = -80f, ry = 80f) }
        val c = leaf.path.commands
        // A circle-equivalent ellipse: MoveTo at (cx+r, cy) = (180, 100).
        assertEquals(PathCommand.MoveTo(180f, 100f), c[0])
        // Bounds should reflect the mirrored circle: centered at (100,100), r=80.
        assertEquals(Rect(20f, 20f, 160f, 160f), leaf.bounds)
    }

    @Test
    fun `ellipse with negative ry mirrors rx to produce a circle`() {
        // negative-ry-attribute.svg: cx=100 cy=100 rx=80 ry=-80
        // Expected: renders as circle with both radii = 80.
        val leaf = projectSingle { ellipse(cx = 100f, cy = 100f, rx = 80f, ry = -80f) }
        val c = leaf.path.commands
        // A circle-equivalent ellipse: MoveTo at (cx+r, cy) = (180, 100).
        assertEquals(PathCommand.MoveTo(180f, 100f), c[0])
        // Bounds should reflect the mirrored circle: centered at (100,100), r=80.
        assertEquals(Rect(20f, 20f, 160f, 160f), leaf.bounds)
    }

    @Test
    fun `ellipse with both radii negative projects to nothing`() {
        // negative-rx-and-ry-attributes.svg: rx=-80 ry=-60
        // Both invalid with no valid counterpart to mirror → no ellipse.
        // resvg score 100 (blank-vs-blank) confirms this.
        projectNothing { ellipse(cx = 90f, cy = 100f, rx = -80f, ry = -60f) }
    }

    // ---- line -----------------------------------------------------------

    @Test
    fun `line projects to MoveTo plus LineTo with endpoint AABB bounds`() {
        val leaf = projectSingle { line(x1 = 30f, y1 = 10f, x2 = 10f, y2 = 50f) }
        assertEquals(
            persistentListOf<PathCommand>(
                PathCommand.MoveTo(30f, 10f),
                PathCommand.LineTo(10f, 50f),
            ),
            leaf.path.commands,
        )
        assertEquals(Rect(10f, 10f, 20f, 40f), leaf.bounds)
    }

    // ---- polygon / polyline ----------------------------------------------

    @Test
    fun `polygon projects to a closed point chain`() {
        val leaf =
            projectSingle {
                polygon(points = persistentListOf(Point(0f, 0f), Point(10f, 0f), Point(5f, 8f)))
            }
        assertEquals(
            persistentListOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(5f, 8f),
                PathCommand.Close,
            ),
            leaf.path.commands,
        )
        assertEquals(Rect(0f, 0f, 10f, 8f), leaf.bounds)
    }

    @Test
    fun `polyline projects to an open point chain`() {
        val leaf =
            projectSingle {
                polyline(points = persistentListOf(Point(0f, 0f), Point(10f, 0f), Point(5f, 8f)))
            }
        assertEquals(
            persistentListOf<PathCommand>(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(5f, 8f),
            ),
            leaf.path.commands,
        )
    }

    @Test
    fun `points lists with fewer than two points project to nothing`() {
        projectNothing { polygon(points = persistentListOf(Point(1f, 1f))) }
        projectNothing { polyline(points = persistentListOf()) }
    }

    // ---- paint resolution -------------------------------------------------

    @Test
    fun `unset fill resolves to the initial solid black`() {
        val leaf = projectSingle { rect(x = 0f, y = 0f, width = 1f, height = 1f) }
        val initialBlack = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))
        assertEquals(initialBlack, leaf.fill)
    }

    @Test
    fun `explicit fill values pass through unchanged`() {
        val red = Paint.Solid(TestColors.RED)
        assertEquals(
            ResolvedPaint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
            projectSingle {
                rect(x = 0f, y = 0f, width = 1f, height = 1f, style = Style(fill = red))
            }.fill,
        )
        assertEquals(
            ResolvedPaint.None,
            projectSingle {
                ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 1f, style = Style(fill = Paint.None))
            }.fill,
        )
        // SEMANTIC MIGRATION: currentColor is resolved by the
        // cascade — a projected leaf can no longer carry Paint.CurrentColor.
        // With Style.INITIAL.color == black, fill=currentColor resolves to
        // solid black. (The pre-09 model asserted the leaf still held the
        // unresolved Paint.CurrentColor sentinel.)
        assertEquals(
            ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
            projectSingle {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
            }.fill,
        )
    }

    // ---- a11y nodes --------------------------------------------------------

    /** @covers SVG11.5.4.01 */
    @Test
    fun `a11y nodes project to no renderables`() {
        projectNothing {
            title("A circle sample")
            desc("Longer description")
            metadata("<rdf/>")
        }
    }

    @Test
    fun `a11y nodes survive in the document tree via walk`() {
        lateinit var t: SvgTitle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    t = title("hello")
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        val walked = mutableListOf<SvgNode>()
        doc.walk { walked.add(it) }
        assertTrue(walked.contains(t), "title should be reachable via walk()")
        assertEquals(t, doc.findById(t.nodeId))
    }
}
