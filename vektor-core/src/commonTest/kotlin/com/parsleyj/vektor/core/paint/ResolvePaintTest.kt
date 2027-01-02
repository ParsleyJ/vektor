package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail
import com.parsleyj.vektor.build.document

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
    private val green = Color.Resolved(r = 0f, g = 0.5f, b = 0f, a = 1f)

    @Test
    fun `Solid fill with fillOpacity and opacity premultiplied into color alpha`() {
        // fill=Solid(red a=1), fillOpacity=0.5, opacity=0.5 → leaf.fill == Solid(red a=0.25)
        val style =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                fillOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style = style)
        val fill = solidOf(paint = leaf.fill)
        assertEquals(expected = 1f, actual = fill.color.r, message = "red channel must be 1.0")
        assertEquals(expected = 0f, actual = fill.color.g, message = "green channel must be 0.0")
        assertEquals(expected = 0f, actual = fill.color.b, message = "blue channel must be 0.0")
        assertCloseTo(
            expected = 0.25f,
            actual = fill.color.a,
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
        val leaf = projectCircle(style = style)
        assertEquals(
            expected = ResolvedPaint.None,
            actual = leaf.fill,
            message = "Paint.None must always resolve to ResolvedPaint.None",
        )
    }

    @Test
    fun `Paint Ref fill resolves to the referenced gradient with composed alpha`() {
        // fill=Paint.Ref("g1"), fillOpacity=0.5, opacity=1 → Linear(alpha=0.5)
        val style =
            Style(
                fill = Paint.Ref(id = "g1"),
                fillOpacity = 0.5f,
                opacity = 1f,
            )
        val leaf = projectRectWithGradient(style = style, refId = "g1")
        val fill = linearOf(paint = leaf.fill)
        assertEquals(expected = 2, actual = fill.stops.size, message = "the gradient's stops are carried")
        assertCloseTo(
            expected = 0.5f,
            actual = fill.alpha,
            message = "gradient alpha must be fillOpacity × opacity = 0.5 × 1.0 = 0.5",
        )
    }

    /** @covers SVG11.11.3.01 */
    @Test
    fun `unset fill resolves to INITIAL black at full alpha`() {
        // No fill specified → INITIAL black (r=0, g=0, b=0, a=1)
        val leaf = projectCircle(style = Style())
        assertEquals(
            expected = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            actual = leaf.fill,
            message = "unset fill must fall back to INITIAL solid black",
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
        val leaf = projectCircle(style = style)
        val fill = solidOf(paint = leaf.fill)
        assertEquals(expected = green.r, actual = fill.color.r, message = "r must match green.r")
        assertEquals(expected = green.g, actual = fill.color.g, message = "g must match green.g")
        assertEquals(expected = green.b, actual = fill.color.b, message = "b must match green.b")
    }

    /** @covers SVG11.12.2.04 */
    @Test
    fun `Paint CurrentColor with no color in style resolves to INITIAL black`() {
        // fill=CurrentColor, no color set → INITIAL black
        val style = Style(fill = Paint.CurrentColor)
        val leaf = projectCircle(style = style)
        val fill = solidOf(paint = leaf.fill)
        assertEquals(
            expected = TestColors.BLACK,
            actual = fill.color,
            message = "fill=CurrentColor with no color must resolve to INITIAL black",
        )
    }

    @Test
    fun `Paint Solid whose Color is Color CurrentColor resolves using style color`() {
        // Paint.Solid(Color.CurrentColor) + style.color=green → Solid(green)
        // This tests the Color-level sentinel, distinct from Paint.CurrentColor.
        val style =
            Style(
                fill = Paint.Solid(color = Color.CurrentColor),
                color = green,
            )
        val leaf = projectCircle(style = style)
        val fill = solidOf(paint = leaf.fill)
        assertEquals(expected = green.r, actual = fill.color.r, message = "r must resolve to green.r")
        assertEquals(expected = green.g, actual = fill.color.g, message = "g must resolve to green.g")
        assertEquals(expected = green.b, actual = fill.color.b, message = "b must resolve to green.b")
    }

    // ========== RESOLVE FILL ==================================================

    /** @covers SVG11.11.3.02 */
    @Test
    fun `fillRule unset defaults to NonZero`() {
        val leaf = projectCircle(style = Style())
        assertEquals(
            expected = FillRule.NonZero,
            actual = leaf.fillRule,
            message = "unset fillRule must default to NonZero",
        )
    }

    /** @covers SVG11.11.3.03 */
    @Test
    fun `fillRule EvenOdd is preserved`() {
        val leaf = projectCircle(style = Style(fillRule = FillRule.EvenOdd))
        assertEquals(
            expected = FillRule.EvenOdd,
            actual = leaf.fillRule,
            message = "explicitly set EvenOdd fillRule must be preserved",
        )
    }

    @Test
    fun `no stroke set anywhere yields null stroke`() {
        // Initial stroke is Paint.None → no ResolvedStroke
        val leaf = projectCircle(style = Style())
        assertNull(actual = leaf.stroke, message = "unset stroke must resolve to null (INITIAL is Paint.None)")
    }

    @Test
    fun `Solid stroke with no other stroke props produces ResolvedStroke with INITIAL defaults`() {
        // stroke=Solid(red), width unset → ResolvedStroke(width=1, Butt, Miter, 4, empty, 0)
        val style = Style(stroke = Paint.Solid(color = TestColors.RED))
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke but got null")
        assertCloseTo(expected = 1f, actual = stroke.width, message = "unset strokeWidth must default to 1 (INITIAL)")
        assertEquals(
            expected = StrokeLineCap.Butt,
            actual = stroke.lineCap,
            message = "unset lineCap must default to Butt",
        )
        assertEquals(
            expected = StrokeLineJoin.Miter,
            actual = stroke.lineJoin,
            message = "unset lineJoin must default to Miter",
        )
        assertCloseTo(expected = 4f, actual = stroke.miterLimit, message = "unset miterLimit must default to 4")
        assertEquals(
            expected = persistentListOf<Float>(),
            actual = stroke.dashArray,
            message = "unset dashArray must default to empty",
        )
        assertCloseTo(expected = 0f, actual = stroke.dashOffset, message = "unset dashOffset must default to 0")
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
                stroke = Paint.Solid(color = TestColors.RED),
                strokeOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke but got null")
        val paint = solidOf(paint = stroke.paint)
        assertCloseTo(
            expected = 0.5f,
            actual = paint.color.a,
            message = "stroke paint alpha must be strokeOpacity only = 0.5",
        )
        assertCloseTo(
            expected = 0.5f,
            actual = leaf.opacity,
            message = "element opacity must ride PathLike.opacity (both paints active)",
        )
    }

    @Test
    fun `Solid stroke folds element opacity when fill is none`() {
        val style =
            Style(
                fill = Paint.None,
                stroke = Paint.Solid(color = TestColors.RED),
                strokeOpacity = 0.5f,
                opacity = 0.5f,
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke but got null")
        val paint = solidOf(paint = stroke.paint)
        assertCloseTo(
            expected = 0.25f,
            actual = paint.color.a,
            message = "single-paint leaf folds strokeOpacity × opacity = 0.25 exactly",
        )
        assertCloseTo(expected = 1f, actual = leaf.opacity, message = "no layer needed for a single paint")
    }

    @Test
    fun `Paint None stroke resolves to null`() {
        val style = Style(stroke = Paint.None)
        val leaf = projectCircle(style = style)
        assertNull(actual = leaf.stroke, message = "stroke=Paint.None must resolve to null")
    }

    /** @covers SVG11.11.4.03 */
    @Test
    fun `strokeWidth zero resolves to null stroke`() {
        val style = Style(stroke = Paint.Solid(color = TestColors.RED), strokeWidth = 0f)
        val leaf = projectCircle(style = style)
        assertNull(actual = leaf.stroke, message = "strokeWidth=0 must resolve to null (no stroke rendered)")
    }

    /** @covers SVG11.11.4.02 */
    @Test
    fun `strokeWidth negative resolves to null stroke`() {
        val style = Style(stroke = Paint.Solid(color = TestColors.RED), strokeWidth = -2f)
        val leaf = projectCircle(style = style)
        assertNull(actual = leaf.stroke, message = "strokeWidth=-2 must resolve to null (non-positive = no stroke)")
    }

    // ========== RESOLVE STROKE ================================================

    @Test
    fun `even-length dash array is preserved unchanged`() {
        // [4, 2] is already even → preserved as-is
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeDashArray = persistentListOf(4f, 2f),
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke")
        assertEquals(
            expected = persistentListOf(4f, 2f),
            actual = stroke.dashArray,
            message = "even-length dash array must be preserved",
        )
    }

    /** @covers SVG11.11.4.08 */
    @Test
    fun `odd-length dash array is doubled`() {
        // [4] → [4, 4] (SVG spec: odd-count is repeated)
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeDashArray = persistentListOf(4f),
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke")
        assertEquals(
            expected = persistentListOf(4f, 4f),
            actual = stroke.dashArray,
            message = "odd-length dash array must be doubled to even",
        )
    }

    @Test
    fun `dash array with any negative element collapses to empty`() {
        // [4, -1] → empty (any negative collapses to solid stroke)
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeDashArray = persistentListOf(4f, -1f),
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke")
        assertEquals(
            expected = persistentListOf<Float>(),
            actual = stroke.dashArray,
            message = "dash array with a negative value must collapse to empty",
        )
    }

    /** @covers SVG11.11.4.09 */
    @Test
    fun `all-zero dash array collapses to empty`() {
        // [0, 0] → empty
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeDashArray = persistentListOf(0f, 0f),
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke")
        assertEquals(
            expected = persistentListOf<Float>(),
            actual = stroke.dashArray,
            message = "all-zero dash array must collapse to empty",
        )
    }

    /** @covers SVG11.11.4.10 */
    @Test
    fun `dashOffset is carried through to ResolvedStroke`() {
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeDashArray = persistentListOf(4f, 2f),
                strokeDashOffset = 3f,
            )
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke")
        assertCloseTo(
            expected = 3f,
            actual = stroke.dashOffset,
            message = "dashOffset must be carried to ResolvedStroke",
        )
    }

    @Test
    fun `Paint Ref stroke produces a ResolvedStroke with the gradient paint`() {
        val style =
            Style(
                fill = Paint.None,
                stroke = Paint.Ref(id = "p"),
                strokeWidth = 2f,
                strokeOpacity = 1f,
                opacity = 1f,
            )
        val leaf = projectRectWithGradient(style = style, refId = "p")
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke for a gradient stroke paint")
        val paint = linearOf(paint = stroke.paint)
        assertCloseTo(
            expected = 1f,
            actual = paint.alpha,
            message = "stroke gradient alpha composed from stroke-opacity",
        )
    }

    @Test
    fun `an unresolvable Ref stroke paints nothing`() {
        val style =
            Style(
                stroke = Paint.Ref(id = "missing"),
                strokeWidth = 2f,
            )
        val leaf = projectCircle(style = style)
        assertEquals(
            expected = null,
            actual = leaf.stroke,
            message = "a dangling stroke reference must not produce a stroke",
        )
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
        val leaf = projectCircle(style = style)
        val stroke = leaf.stroke ?: fail(message = "expected a ResolvedStroke for stroke=CurrentColor")
        val paint = solidOf(paint = stroke.paint)
        assertEquals(expected = green.r, actual = paint.color.r, message = "r must match green.r")
        assertEquals(expected = green.g, actual = paint.color.g, message = "g must match green.g")
        assertEquals(expected = green.b, actual = paint.color.b, message = "b must match green.b")
    }

    @Test
    fun `bounds are outset by half strokeWidth when stroked`() {
        // rect 10..40 × 10..30, strokeWidth=4 → bounds Rect(8, 8, 34, 24)
        // geometry bounds: Rect(10, 10, 30, 20) → outset by 4/2=2 on each side
        val style =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeWidth = 4f,
            )
        val leaf = projectRect(style = style)
        assertEquals(
            expected = Rect(x = 8f, y = 8f, width = 34f, height = 24f),
            actual = leaf.bounds,
            message = "stroked rect bounds must be outset by strokeWidth/2 on each side",
        )
    }

    @Test
    fun `bounds without stroke are unchanged`() {
        // Same rect without stroke: Rect(10, 10, 30, 20)
        val leaf = projectRect(style = Style(fill = Paint.Solid(color = TestColors.RED)))
        assertEquals(
            expected = Rect(x = 10f, y = 10f, width = 30f, height = 20f),
            actual = leaf.bounds,
            message = "unstroked rect bounds must be unchanged",
        )
    }

    @Test
    fun `renderTree with inheriting cascade delivers fill to leaf`() {
        // VektorPipeline.renderTree(Build.document { svg(style fill=red) { circle(unset) } })
        // → single leaf with fill Solid(red, alpha=1)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fill = Paint.Solid(color = TestColors.RED)),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val tree = VektorPipeline.renderTree(document = doc)
        assertEquals(expected = 1, actual = tree.size, message = "expected one root Container")
        val root = containerOf(node = tree[0])
        assertEquals(expected = 1, actual = root.children.size, message = "expected one leaf")
        val leaf = pathLikeOf(node = root.children[0])
        val fill = solidOf(paint = leaf.fill)
        assertEquals(expected = 1f, actual = fill.color.r, message = "fill color must be red (r=1)")
        assertEquals(expected = 0f, actual = fill.color.g, message = "fill color must be red (g=0)")
        assertEquals(expected = 0f, actual = fill.color.b, message = "fill color must be red (b=0)")
        assertCloseTo(expected = 1f, actual = fill.color.a, message = "fill alpha must be 1 (no opacity reduction)")
    }

    /** Project a single rect with [style] and return the [PathLike]. */
    private fun projectRect(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 10f, y = 10f, width = 30f, height = 20f, style = style)
                }
            }
        val root = containerOf(node = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return pathLikeOf(node = root.children.single())
    }

    /** Project a single circle with [style] and return the [PathLike]. */
    private fun projectCircle(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = style)
                }
            }
        val root = containerOf(node = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return pathLikeOf(node = root.children.single())
    }

    /** Narrow to [Container] without a cast, per the sealed-hierarchy house rule. */
    private fun containerOf(node: Renderable): Container =
        when (node) {
            is Container -> node

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail(message = "expected a Container, got ${node::class.simpleName}")
        }

    /** Narrow to [PathLike] without a cast, per the sealed-hierarchy house rule. */
    private fun pathLikeOf(node: Renderable): PathLike =
        when (node) {
            is PathLike -> node

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail(message = "expected a PathLike, got ${node::class.simpleName}")
        }

    // ========== BOUNDS OUTSET =================================================

    /** Narrow to [ResolvedPaint.Solid] without a cast. */
    private fun solidOf(paint: ResolvedPaint): ResolvedPaint.Solid =
        when (paint) {
            is ResolvedPaint.Solid -> paint

            ResolvedPaint.None,
            is ResolvedPaint.Linear,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Pattern,
            -> fail(message = "expected ResolvedPaint.Solid, got $paint")
        }

    /** Narrow to [ResolvedPaint.Linear] without a cast. */
    private fun linearOf(paint: ResolvedPaint): ResolvedPaint.Linear =
        when (paint) {
            is ResolvedPaint.Linear -> paint

            ResolvedPaint.None,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Solid,
            is ResolvedPaint.Pattern,
            -> fail(message = "expected ResolvedPaint.Linear, got $paint")
        }

    // ========== PIPELINE E2E ==================================================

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
                            stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
                            stop(offset = 1f, color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))
                        }
                    }
                    rect(x = 10f, y = 10f, width = 30f, height = 20f, style = style)
                }
            }
        val root = containerOf(node = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return pathLikeOf(node = root.children.single())
    }
}
