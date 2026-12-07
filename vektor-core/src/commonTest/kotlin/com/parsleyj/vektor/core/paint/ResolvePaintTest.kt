package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Tests for fill resolution, stroke resolution, and the bounds-outset
 * contract — all driven through [BasicShapesProjectGeometry].
 *
 * Also includes a pipeline E2E test through [VektorPipeline.renderTree] with
 * the real [InheritingCascadeStyle] binding.
 *
 * Tests use the [projectRect]/[projectCircle] helpers modelled on
 * [ShapeProjectionTest]'s idiom: build a one-shape document and extract
 * the projected leaf.
 */
class ResolvePaintTest {
    private val pg = BasicShapesProjectGeometry()

    // Convenience colours
    private val green = Color.Resolved(0f, 0.5f, 0f, 1f)

    /** Project a single rect with [style] and return the [PathLike]. */
    private fun projectRect(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 10f, y = 10f, width = 30f, height = 20f, style = style)
                }
            }
        val root = containerOf(pg(doc, { false }, null, NoopIssueSink).single())
        return pathLikeOf(root.children.single())
    }

    /** Project a single circle with [style] and return the [PathLike]. */
    private fun projectCircle(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = style)
                }
            }
        val root = containerOf(pg(doc, { false }, null, NoopIssueSink).single())
        return pathLikeOf(root.children.single())
    }

    /** Narrow to [Container] without a cast, per the sealed-hierarchy house rule. */
    private fun containerOf(node: Renderable): Container =
        when (node) {
            is Container -> node

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail("expected a Container, got ${node::class.simpleName}")
        }

    /** Narrow to [PathLike] without a cast, per the sealed-hierarchy house rule. */
    private fun pathLikeOf(node: Renderable): PathLike =
        when (node) {
            is PathLike -> node

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail("expected a PathLike, got ${node::class.simpleName}")
        }

    /** Narrow to [ResolvedPaint.Solid] without a cast. */
    private fun solidOf(paint: ResolvedPaint): ResolvedPaint.Solid =
        when (paint) {
            is ResolvedPaint.Solid -> paint

            ResolvedPaint.None,
            is ResolvedPaint.Linear,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Pattern,
            -> fail("expected ResolvedPaint.Solid, got $paint")
        }

    /** Narrow to [ResolvedPaint.Linear] without a cast. */
    private fun linearOf(paint: ResolvedPaint): ResolvedPaint.Linear =
        when (paint) {
            is ResolvedPaint.Linear -> paint

            ResolvedPaint.None,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Solid,
            is ResolvedPaint.Pattern,
            -> fail("expected ResolvedPaint.Linear, got $paint")
        }

    /** Project one rect that references a defs linear gradient by [refId]. */
    private fun projectRectWithGradient(
        style: Style,
        refId: String,
    ): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        linearGradient(id = refId) {
                            stop(0f, Color.Resolved(1f, 0f, 0f, 1f))
                            stop(1f, Color.Resolved(0f, 0f, 1f, 1f))
                        }
                    }
                    rect(x = 10f, y = 10f, width = 30f, height = 20f, style = style)
                }
            }
        val root = containerOf(pg(doc, { false }, null, NoopIssueSink).single())
        return pathLikeOf(root.children.single())
    }

    // ========== RESOLVE FILL ==================================================

    @Test
    fun `Solid fill with fillOpacity and opacity premultiplied into color alpha`() {
        // fill=Solid(red a=1), fillOpacity=0.5, opacity=0.5 → leaf.fill == Solid(red a=0.25)
        val style =
            Style(
                fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                fillOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style)
        val fill = solidOf(leaf.fill)
        assertEquals(1f, fill.color.r, "red channel must be 1.0")
        assertEquals(0f, fill.color.g, "green channel must be 0.0")
        assertEquals(0f, fill.color.b, "blue channel must be 0.0")
        assertCloseTo(
            0.25f,
            fill.color.a,
            message = "alpha must be fillOpacity × opacity = 0.5 × 0.5 = 0.25",
        )
    }

    @Test
    fun `Paint None fill resolves to ResolvedPaint None regardless of opacity`() {
        val style =
            Style(
                fill = Paint.None,
                fillOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style)
        assertEquals(
            ResolvedPaint.None,
            leaf.fill,
            "Paint.None must always resolve to ResolvedPaint.None",
        )
    }

    @Test
    fun `Paint Ref fill resolves to the referenced gradient with composed alpha`() {
        // fill=Paint.Ref("g1"), fillOpacity=0.5, opacity=1 → Linear(alpha=0.5)
        val style =
            Style(
                fill = Paint.Ref("g1"),
                fillOpacity = 0.5f,
                opacity = 1f,
            )
        val leaf = projectRectWithGradient(style, refId = "g1")
        val fill = linearOf(leaf.fill)
        assertEquals(2, fill.stops.size, "the gradient's stops are carried")
        assertCloseTo(
            0.5f,
            fill.alpha,
            message = "gradient alpha must be fillOpacity × opacity = 0.5 × 1.0 = 0.5",
        )
    }

    /** @covers SVG11.11.3.01 */
    @Test
    fun `unset fill resolves to INITIAL black at full alpha`() {
        // No fill specified → INITIAL black (r=0, g=0, b=0, a=1)
        val leaf = projectCircle(Style())
        assertEquals(
            ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
            leaf.fill,
            "unset fill must fall back to INITIAL solid black",
        )
    }

    /** @covers SVG11.12.2.01 */
    @Test
    fun `Paint CurrentColor with style color set resolves to Solid of that color`() {
        // fill=CurrentColor, style.color=green → Solid(green)
        // This is the pipeline-violation path (cascade should have resolved it);
        // the projection must still handle it as a defensive fallback.
        val style =
            Style(
                fill = Paint.CurrentColor,
                color = green,
            )
        val leaf = projectCircle(style)
        val fill = solidOf(leaf.fill)
        assertEquals(green.r, fill.color.r, "r must match green.r")
        assertEquals(green.g, fill.color.g, "g must match green.g")
        assertEquals(green.b, fill.color.b, "b must match green.b")
    }

    /** @covers SVG11.12.2.04 */
    @Test
    fun `Paint CurrentColor with no color in style resolves to INITIAL black`() {
        // fill=CurrentColor, no color set → INITIAL black
        val style = Style(fill = Paint.CurrentColor)
        val leaf = projectCircle(style)
        val fill = solidOf(leaf.fill)
        assertEquals(
            TestColors.BLACK,
            fill.color,
            "fill=CurrentColor with no color must resolve to INITIAL black",
        )
    }

    @Test
    fun `Paint Solid whose Color is Color CurrentColor resolves using style color`() {
        // Paint.Solid(Color.CurrentColor) + style.color=green → Solid(green)
        // This tests the Color-level sentinel, distinct from Paint.CurrentColor.
        val style =
            Style(
                fill = Paint.Solid(Color.CurrentColor),
                color = green,
            )
        val leaf = projectCircle(style)
        val fill = solidOf(leaf.fill)
        assertEquals(green.r, fill.color.r, "r must resolve to green.r")
        assertEquals(green.g, fill.color.g, "g must resolve to green.g")
        assertEquals(green.b, fill.color.b, "b must resolve to green.b")
    }

    /** @covers SVG11.11.3.02 */
    @Test
    fun `fillRule unset defaults to NonZero`() {
        val leaf = projectCircle(Style())
        assertEquals(
            FillRule.NonZero,
            leaf.fillRule,
            "unset fillRule must default to NonZero",
        )
    }

    /** @covers SVG11.11.3.03 */
    @Test
    fun `fillRule EvenOdd is preserved`() {
        val leaf = projectCircle(Style(fillRule = FillRule.EvenOdd))
        assertEquals(
            FillRule.EvenOdd,
            leaf.fillRule,
            "explicitly set EvenOdd fillRule must be preserved",
        )
    }

    // ========== RESOLVE STROKE ================================================

    @Test
    fun `no stroke set anywhere yields null stroke`() {
        // Initial stroke is Paint.None → no ResolvedStroke
        val leaf = projectCircle(Style())
        assertNull(leaf.stroke, "unset stroke must resolve to null (INITIAL is Paint.None)")
    }

    @Test
    fun `Solid stroke with no other stroke props produces ResolvedStroke with INITIAL defaults`() {
        // stroke=Solid(red), width unset → ResolvedStroke(width=1, Butt, Miter, 4, empty, 0)
        val style = Style(stroke = Paint.Solid(TestColors.RED))
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke but got null")
        assertCloseTo(1f, stroke.width, message = "unset strokeWidth must default to 1 (INITIAL)")
        assertEquals(StrokeLineCap.Butt, stroke.lineCap, "unset lineCap must default to Butt")
        assertEquals(StrokeLineJoin.Miter, stroke.lineJoin, "unset lineJoin must default to Miter")
        assertCloseTo(4f, stroke.miterLimit, message = "unset miterLimit must default to 4")
        assertEquals(
            persistentListOf<Float>(),
            stroke.dashArray,
            "unset dashArray must default to empty",
        )
        assertCloseTo(0f, stroke.dashOffset, message = "unset dashOffset must default to 0")
    }

    // SEMANTIC MIGRATION: this test originally pinned
    // strokeOpacity × opacity = 0.25 baked into the stroke alpha. With fill
    // unset the leaf falls back to INITIAL black fill, so BOTH paints are
    // active — the hybrid rule now keeps paint alphas free of element
    // opacity and routes it to PathLike.opacity for the renderer's
    // saveLayer (otherwise the stroke would blend against its own fill).
    @Test
    fun `Solid stroke alpha excludes element opacity when fill also paints`() {
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke but got null")
        val paint = solidOf(stroke.paint)
        assertCloseTo(
            0.5f,
            paint.color.a,
            message = "stroke paint alpha must be strokeOpacity only = 0.5",
        )
        assertCloseTo(
            0.5f,
            leaf.opacity,
            message = "element opacity must ride PathLike.opacity (both paints active)",
        )
    }

    @Test
    fun `Solid stroke folds element opacity when fill is none`() {
        val style =
            Style(
                fill = Paint.None,
                stroke = Paint.Solid(TestColors.RED),
                strokeOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke but got null")
        val paint = solidOf(stroke.paint)
        assertCloseTo(
            0.25f,
            paint.color.a,
            message = "single-paint leaf folds strokeOpacity × opacity = 0.25 exactly",
        )
        assertCloseTo(1f, leaf.opacity, message = "no layer needed for a single paint")
    }

    @Test
    fun `Paint None stroke resolves to null`() {
        val style = Style(stroke = Paint.None)
        val leaf = projectCircle(style)
        assertNull(leaf.stroke, "stroke=Paint.None must resolve to null")
    }

    /** @covers SVG11.11.4.03 */
    @Test
    fun `strokeWidth zero resolves to null stroke`() {
        val style = Style(stroke = Paint.Solid(TestColors.RED), strokeWidth = 0f)
        val leaf = projectCircle(style)
        assertNull(leaf.stroke, "strokeWidth=0 must resolve to null (no stroke rendered)")
    }

    /** @covers SVG11.11.4.02 */
    @Test
    fun `strokeWidth negative resolves to null stroke`() {
        val style = Style(stroke = Paint.Solid(TestColors.RED), strokeWidth = -2f)
        val leaf = projectCircle(style)
        assertNull(leaf.stroke, "strokeWidth=-2 must resolve to null (non-positive = no stroke)")
    }

    @Test
    fun `even-length dash array is preserved unchanged`() {
        // [4, 2] is already even → preserved as-is
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeDashArray = persistentListOf(4f, 2f),
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke")
        assertEquals(
            persistentListOf(4f, 2f),
            stroke.dashArray,
            "even-length dash array must be preserved",
        )
    }

    /** @covers SVG11.11.4.08 */
    @Test
    fun `odd-length dash array is doubled`() {
        // [4] → [4, 4] (SVG spec: odd-count is repeated)
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeDashArray = persistentListOf(4f),
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke")
        assertEquals(
            persistentListOf(4f, 4f),
            stroke.dashArray,
            "odd-length dash array must be doubled to even",
        )
    }

    @Test
    fun `dash array with any negative element collapses to empty`() {
        // [4, -1] → empty (any negative collapses to solid stroke)
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeDashArray = persistentListOf(4f, -1f),
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke")
        assertEquals(
            persistentListOf<Float>(),
            stroke.dashArray,
            "dash array with a negative value must collapse to empty",
        )
    }

    /** @covers SVG11.11.4.09 */
    @Test
    fun `all-zero dash array collapses to empty`() {
        // [0, 0] → empty
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeDashArray = persistentListOf(0f, 0f),
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke")
        assertEquals(
            persistentListOf<Float>(),
            stroke.dashArray,
            "all-zero dash array must collapse to empty",
        )
    }

    /** @covers SVG11.11.4.10 */
    @Test
    fun `dashOffset is carried through to ResolvedStroke`() {
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeDashArray = persistentListOf(4f, 2f),
                strokeDashOffset = 3f,
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke")
        assertCloseTo(3f, stroke.dashOffset, message = "dashOffset must be carried to ResolvedStroke")
    }

    @Test
    fun `Paint Ref stroke produces a ResolvedStroke with the gradient paint`() {
        val style =
            Style(
                fill = Paint.None,
                stroke = Paint.Ref("p"),
                strokeWidth = 2f,
                strokeOpacity = 1f,
                opacity = 1f,
            )
        val leaf = projectRectWithGradient(style, refId = "p")
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke for a gradient stroke paint")
        val paint = linearOf(stroke.paint)
        assertCloseTo(1f, paint.alpha, message = "stroke gradient alpha composed from stroke-opacity")
    }

    @Test
    fun `an unresolvable Ref stroke paints nothing`() {
        val style =
            Style(
                stroke = Paint.Ref("missing"),
                strokeWidth = 2f,
            )
        val leaf = projectCircle(style)
        assertEquals(null, leaf.stroke, "a dangling stroke reference must not produce a stroke")
    }

    @Test
    fun `stroke Paint CurrentColor with style color set resolves through PaintProjection to that color`() {
        // stroke=CurrentColor, style.color=green → ResolvedStroke.paint == Solid(green)
        // Companion to the fill-side Paint.CurrentColor test; exercises the
        // defensive Paint.CurrentColor branch in PaintProjection.projectStroke.
        val style =
            Style(
                fill = Paint.None,
                stroke = Paint.CurrentColor,
                strokeWidth = 1f,
                color = green,
            )
        val leaf = projectCircle(style)
        val stroke = leaf.stroke ?: fail("expected a ResolvedStroke for stroke=CurrentColor")
        val paint = solidOf(stroke.paint)
        assertEquals(green.r, paint.color.r, "r must match green.r")
        assertEquals(green.g, paint.color.g, "g must match green.g")
        assertEquals(green.b, paint.color.b, "b must match green.b")
    }

    // ========== BOUNDS OUTSET =================================================

    @Test
    fun `bounds are outset by half strokeWidth when stroked`() {
        // rect 10..40 × 10..30, strokeWidth=4 → bounds Rect(8, 8, 34, 24)
        // geometry bounds: Rect(10, 10, 30, 20) → outset by 4/2=2 on each side
        val style =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeWidth = 4f,
            )
        val leaf = projectRect(style)
        assertEquals(
            Rect(8f, 8f, 34f, 24f),
            leaf.bounds,
            "stroked rect bounds must be outset by strokeWidth/2 on each side",
        )
    }

    @Test
    fun `bounds without stroke are unchanged`() {
        // Same rect without stroke: Rect(10, 10, 30, 20)
        val leaf = projectRect(Style(fill = Paint.Solid(TestColors.RED)))
        assertEquals(
            Rect(10f, 10f, 30f, 20f),
            leaf.bounds,
            "unstroked rect bounds must be unchanged",
        )
    }

    // ========== PIPELINE E2E ==================================================

    @Test
    fun `renderTree with inheriting cascade delivers fill to leaf`() {
        // VektorPipeline.renderTree(Build.document { svg(style fill=red) { circle(unset) } })
        // → single leaf with fill Solid(red, alpha=1)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fill = Paint.Solid(TestColors.RED)),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val tree = VektorPipeline.renderTree(doc)
        assertEquals(1, tree.size, "expected one root Container")
        val root = containerOf(tree[0])
        assertEquals(1, root.children.size, "expected one leaf")
        val leaf = pathLikeOf(root.children[0])
        val fill = solidOf(leaf.fill)
        assertEquals(1f, fill.color.r, "fill color must be red (r=1)")
        assertEquals(0f, fill.color.g, "fill color must be red (g=0)")
        assertEquals(0f, fill.color.b, "fill color must be red (b=0)")
        assertCloseTo(1f, fill.color.a, message = "fill alpha must be 1 (no opacity reduction)")
    }
}
