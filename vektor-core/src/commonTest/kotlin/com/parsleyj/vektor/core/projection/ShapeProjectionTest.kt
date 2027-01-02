package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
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
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Projection contracts for the basic shapes: each shape
 * lowers to one [PathLike] with a documented command sequence,
 * node-local bounds, and the `style.fill ?: initial-black` paint
 * resolution; degenerate geometry and a11y nodes project to nothing.
 */
class ShapeProjectionTest {
    private val pg = BasicShapesProjectGeometry()
    private val k = BasicShapesProjectGeometry.KAPPA

    /** @covers SVG11.9.2.09 */
    @Test
    fun `sharp rect projects to a 4-corner closed path`() {
        val leaf = projectSingle { rect(x = 10f, y = 20f, width = 100f, height = 50f) }
        val c = leaf.path.commands
        assertEquals(expected = 5, actual = c.size)
        assertEquals(expected = PathCommand.MoveTo(x = 10f, y = 20f), actual = c[0])
        assertEquals(expected = PathCommand.LineTo(x = 110f, y = 20f), actual = c[1])
        assertEquals(expected = PathCommand.LineTo(x = 110f, y = 70f), actual = c[2])
        assertEquals(expected = PathCommand.LineTo(x = 10f, y = 70f), actual = c[3])
        assertEquals(expected = PathCommand.Close, actual = c[4])
        assertEquals(expected = Rect(x = 10f, y = 20f, width = 100f, height = 50f), actual = leaf.bounds)
    }

    @Test
    fun `rounded rect projects to 4 lines and 4 corner cubics`() {
        val leaf =
            projectSingle {
                rect(x = 0f, y = 0f, width = 100f, height = 60f, rx = 10f, ry = 20f)
            }
        val c = leaf.path.commands
        assertEquals(expected = 10, actual = c.size)
        // Clockwise from the end of the top-left corner arc.
        assertEquals(expected = PathCommand.MoveTo(x = 10f, y = 0f), actual = c[0])
        assertEquals(expected = PathCommand.LineTo(x = 90f, y = 0f), actual = c[1])
        // Top-right corner: ends at (100, 20); controls sit KAPPA-scaled
        // along the tangents.
        val topRight = assertIs<PathCommand.CubicTo>(value = c[2])
        assertCloseTo(expected = 90f + k * 10f, actual = topRight.x1)
        assertCloseTo(expected = 0f, actual = topRight.y1)
        assertCloseTo(expected = 100f, actual = topRight.x2)
        assertCloseTo(expected = 20f - k * 20f, actual = topRight.y2)
        assertCloseTo(expected = 100f, actual = topRight.x)
        assertCloseTo(expected = 20f, actual = topRight.y)
        assertEquals(expected = PathCommand.LineTo(x = 100f, y = 40f), actual = c[3])
        val bottomRight = assertIs<PathCommand.CubicTo>(value = c[4])
        assertCloseTo(expected = 90f, actual = bottomRight.x)
        assertCloseTo(expected = 60f, actual = bottomRight.y)
        assertEquals(expected = PathCommand.LineTo(x = 10f, y = 60f), actual = c[5])
        val bottomLeft = assertIs<PathCommand.CubicTo>(value = c[6])
        assertCloseTo(expected = 0f, actual = bottomLeft.x)
        assertCloseTo(expected = 40f, actual = bottomLeft.y)
        assertEquals(expected = PathCommand.LineTo(x = 0f, y = 20f), actual = c[7])
        val topLeft = assertIs<PathCommand.CubicTo>(value = c[8])
        assertCloseTo(expected = 10f, actual = topLeft.x)
        assertCloseTo(expected = 0f, actual = topLeft.y)
        assertEquals(expected = PathCommand.Close, actual = c[9])
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 100f, height = 60f), actual = leaf.bounds)
    }

    // ---- rect -----------------------------------------------------------

    /** @covers SVG11.9.2.07, SVG11.9.2.08 */
    @Test
    fun `rect rx auto mirrors ry and vice versa`() {
        val fromRy = projectSingle { rect(x = 0f, y = 0f, width = 100f, height = 100f, ry = 8f) }
        assertEquals(expected = PathCommand.MoveTo(x = 8f, y = 0f), actual = fromRy.path.commands[0])

        val fromRx = projectSingle { rect(x = 0f, y = 0f, width = 100f, height = 100f, rx = 8f) }
        assertEquals(expected = PathCommand.MoveTo(x = 8f, y = 0f), actual = fromRx.path.commands[0])
        // Mirrored ry shows in the top-right arc end point (y = ry).
        val corner = assertIs<PathCommand.CubicTo>(value = fromRx.path.commands[2])
        assertCloseTo(expected = 8f, actual = corner.y)
    }

    /** @covers SVG11.9.2.10, SVG11.9.2.11 */
    @Test
    fun `rect corner radii clamp to half width and half height`() {
        val leaf =
            projectSingle {
                rect(x = 0f, y = 0f, width = 100f, height = 40f, rx = 80f, ry = 30f)
            }
        // rx clamps to 50, ry clamps to 20.
        assertEquals(expected = PathCommand.MoveTo(x = 50f, y = 0f), actual = leaf.path.commands[0])
        val corner = assertIs<PathCommand.CubicTo>(value = leaf.path.commands[2])
        assertCloseTo(expected = 100f, actual = corner.x)
        assertCloseTo(expected = 20f, actual = corner.y)
    }

    @Test
    fun `rect with zero or negative rx stays sharp negative treated as auto`() {
        val zero = projectSingle { rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = 0f) }
        assertEquals(expected = 5, actual = zero.path.commands.size)

        // Negative radius is invalid → treated as auto; with the other
        // radius also absent, auto resolves to sharp corners.
        val negative = projectSingle { rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = -5f) }
        assertEquals(expected = 5, actual = negative.path.commands.size)

        // Negative rx with a valid ry mirrors ry like auto does.
        val mirrored =
            projectSingle {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, rx = -5f, ry = 2f)
            }
        assertEquals(expected = PathCommand.MoveTo(x = 2f, y = 0f), actual = mirrored.path.commands[0])
    }

    /** @covers SVG11.9.2.02, SVG11.9.2.04 */
    @Test
    fun `rect with non-positive width or height projects to nothing`() {
        projectNothing { rect(x = 0f, y = 0f, width = 0f, height = 10f) }
        projectNothing { rect(x = 0f, y = 0f, width = 10f, height = -1f) }
    }

    @Test
    fun `ellipse projects to the 4-cubic approximation`() {
        val leaf = projectSingle { ellipse(cx = 50f, cy = 40f, rx = 20f, ry = 10f) }
        val c = leaf.path.commands
        assertEquals(expected = 6, actual = c.size)
        assertEquals(expected = PathCommand.MoveTo(x = 70f, y = 40f), actual = c[0])
        val q1 = assertIs<PathCommand.CubicTo>(value = c[1])
        // First quadrant cubic: controls KAPPA-scaled per-axis, ends at
        // the bottom of the ellipse.
        assertCloseTo(expected = 70f, actual = q1.x1)
        assertCloseTo(expected = 40f + k * 10f, actual = q1.y1)
        assertCloseTo(expected = 50f + k * 20f, actual = q1.x2)
        assertCloseTo(expected = 50f, actual = q1.y2)
        assertCloseTo(expected = 50f, actual = q1.x)
        assertCloseTo(expected = 50f, actual = q1.y)
        val q2 = assertIs<PathCommand.CubicTo>(value = c[2])
        assertCloseTo(expected = 30f, actual = q2.x)
        assertCloseTo(expected = 40f, actual = q2.y)
        val q3 = assertIs<PathCommand.CubicTo>(value = c[3])
        assertCloseTo(expected = 50f, actual = q3.x)
        assertCloseTo(expected = 30f, actual = q3.y)
        val q4 = assertIs<PathCommand.CubicTo>(value = c[4])
        assertCloseTo(expected = 70f, actual = q4.x)
        assertCloseTo(expected = 40f, actual = q4.y)
        assertTrue(actual = c[5] is PathCommand.Close)
        assertEquals(expected = Rect(x = 30f, y = 30f, width = 40f, height = 20f), actual = leaf.bounds)
    }

    /** @covers SVG11.9.4.03, SVG11.9.4.04 */
    @Test
    fun `ellipse with zero radius projects to nothing`() {
        // rx = 0 → no ellipse, per SVG2 (zero is invalid, not auto-mirrored).
        projectNothing { ellipse(cx = 0f, cy = 0f, rx = 0f, ry = 10f) }
        projectNothing { ellipse(cx = 0f, cy = 0f, rx = 10f, ry = 0f) }
    }

    // ---- ellipse --------------------------------------------------------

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
        assertEquals(expected = PathCommand.MoveTo(x = 180f, y = 100f), actual = c[0])
        // Bounds should reflect the mirrored circle: centered at (100,100), r=80.
        assertEquals(expected = Rect(x = 20f, y = 20f, width = 160f, height = 160f), actual = leaf.bounds)
    }

    @Test
    fun `ellipse with negative ry mirrors rx to produce a circle`() {
        // negative-ry-attribute.svg: cx=100 cy=100 rx=80 ry=-80
        // Expected: renders as circle with both radii = 80.
        val leaf = projectSingle { ellipse(cx = 100f, cy = 100f, rx = 80f, ry = -80f) }
        val c = leaf.path.commands
        // A circle-equivalent ellipse: MoveTo at (cx+r, cy) = (180, 100).
        assertEquals(expected = PathCommand.MoveTo(x = 180f, y = 100f), actual = c[0])
        // Bounds should reflect the mirrored circle: centered at (100,100), r=80.
        assertEquals(expected = Rect(x = 20f, y = 20f, width = 160f, height = 160f), actual = leaf.bounds)
    }

    // ---- ellipse SVG2 negative-radius auto-mirroring ----------------------

    @Test
    fun `ellipse with both radii negative projects to nothing`() {
        // negative-rx-and-ry-attributes.svg: rx=-80 ry=-60
        // Both invalid with no valid counterpart to mirror → no ellipse.
        // resvg score 100 (blank-vs-blank) confirms this.
        projectNothing { ellipse(cx = 90f, cy = 100f, rx = -80f, ry = -60f) }
    }

    @Test
    fun `line projects to MoveTo plus LineTo with endpoint AABB bounds`() {
        val leaf = projectSingle { line(x1 = 30f, y1 = 10f, x2 = 10f, y2 = 50f) }
        assertEquals(
            expected =
                persistentListOf<PathCommand>(
                    PathCommand.MoveTo(x = 30f, y = 10f),
                    PathCommand.LineTo(x = 10f, y = 50f),
                ),
            actual = leaf.path.commands,
        )
        assertEquals(expected = Rect(x = 10f, y = 10f, width = 20f, height = 40f), actual = leaf.bounds)
    }

    @Test
    fun `polygon projects to a closed point chain`() {
        val leaf =
            projectSingle {
                polygon(points = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f), Point(x = 5f, y = 8f)))
            }
        assertEquals(
            expected =
                persistentListOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 5f, y = 8f),
                    PathCommand.Close,
                ),
            actual = leaf.path.commands,
        )
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 10f, height = 8f), actual = leaf.bounds)
    }

    // ---- line -----------------------------------------------------------

    @Test
    fun `polyline projects to an open point chain`() {
        val leaf =
            projectSingle {
                polyline(
                    points = persistentListOf(Point(x = 0f, y = 0f), Point(x = 10f, y = 0f), Point(x = 5f, y = 8f)),
                )
            }
        assertEquals(
            expected =
                persistentListOf<PathCommand>(
                    PathCommand.MoveTo(x = 0f, y = 0f),
                    PathCommand.LineTo(x = 10f, y = 0f),
                    PathCommand.LineTo(x = 5f, y = 8f),
                ),
            actual = leaf.path.commands,
        )
    }

    // ---- polygon / polyline ----------------------------------------------

    @Test
    fun `points lists with fewer than two points project to nothing`() {
        projectNothing { polygon(points = persistentListOf(Point(x = 1f, y = 1f))) }
        projectNothing { polyline(points = persistentListOf()) }
    }

    @Test
    fun `unset fill resolves to the initial solid black`() {
        val leaf = projectSingle { rect(x = 0f, y = 0f, width = 1f, height = 1f) }
        val initialBlack = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))
        assertEquals(expected = initialBlack, actual = leaf.fill)
    }

    @Test
    fun `explicit fill values pass through unchanged`() {
        val red = Paint.Solid(color = TestColors.RED)
        assertEquals(
            expected = ResolvedPaint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
            actual =
                projectSingle {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, style = Style(fill = red))
                }.fill,
        )
        assertEquals(
            expected = ResolvedPaint.None,
            actual =
                projectSingle {
                    ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 1f, style = Style(fill = Paint.None))
                }.fill,
        )
        // currentColor is resolved at paint projection, against the
        // element's own cascaded color — the cascade keeps the keyword
        // in fill/stroke. With Style.INITIAL.color == black,
        // fill=currentColor resolves to solid black here.
        assertEquals(
            expected = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            actual =
                projectSingle {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                }.fill,
        )
    }

    // ---- paint resolution -------------------------------------------------

    /** @covers SVG11.5.4.01 */
    @Test
    fun `a11y nodes project to no renderables`() {
        projectNothing {
            title(text = "A circle sample")
            desc(text = "Longer description")
            metadata(rawXml = "<rdf/>")
        }
    }

    @Test
    fun `a11y nodes survive in the document tree via walk`() {
        lateinit var t: SvgTitle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    t = title(text = "hello")
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        val walked = mutableListOf<SvgNode>()
        doc.walk { walked.add(element = it) }
        assertTrue(actual = walked.contains(element = t), message = "title should be reachable via walk()")
        assertEquals(expected = t, actual = doc.findById(id = t.nodeId))
    }

    // ---- a11y nodes --------------------------------------------------------

    private fun projectSingle(block: context(ContainerScope) () -> Unit): PathLike {
        val doc = Build.document { svg(viewBox = null) { block() } }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        assertEquals(expected = 1, actual = root.children.size, message = "expected exactly one projected leaf")
        return root.children[0] as? PathLike ?: fail(message = "child should be a PathLike")
    }

    private fun projectNothing(block: context(ContainerScope) () -> Unit) {
        val doc = Build.document { svg(viewBox = null) { block() } }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        assertEquals(expected = 0, actual = root.children.size, message = "expected no projected leaves")
    }
}
