package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.RootFitToCanvas
import com.parsleyj.vektor.core.projection.ToCanvas
import com.parsleyj.vektor.core.projection.toCanvas
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.testutil.assertCloseTo
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.fail

/**
 * Opacity compositing contracts.
 *
 * `opacity` is group-compositing alpha, not an inherited property: the
 * cascade leaves each node's own value in place (no baking through
 * container boundaries — the product baking double-darkened
 * overlapping siblings). Projection routes it:
 * - containers carry it on [Container.opacity] (renderer saveLayers);
 * - leaves painting BOTH fill and stroke at `opacity < 1` carry it on
 *   [PathLike.opacity] with paint alphas NOT premultiplied by it;
 * - leaves painting at most one of fill/stroke keep the exact fold of
 *   element opacity into that paint's alpha (no layer cost).
 */
class OpacityCompositingTest {
    private val cascade = InheritingCascadeStyle()
    private val pg = BasicShapesProjectGeometry()

    private fun stylable(node: SvgNode): SvgStylable =
        when (node) {
            is SvgStylable -> node

            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            -> fail("expected a stylable node, got ${node::class.simpleName}")
        }

    // ---- cascade: opacity is not inherited, not baked -----------------------

    @Test
    fun `opacity does not bake through container boundaries`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(opacity = 0.5f)) {
                    g(style = Style(opacity = 0.5f)) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        assertEquals(0.5f, g.style.opacity, "g keeps its own opacity, no parent product")
        val child = stylable(g.children.single())
        assertEquals(1f, child.style.opacity, "unset leaf opacity resolves to 1, not the ancestors' product")
    }

    @Test
    fun `leaf keeps its own opacity under a translucent group`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(opacity = 0.5f)) {
                        circle(cx = 0f, cy = 0f, r = 1f, style = Style(opacity = 0.25f))
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val child = stylable(g.children.single())
        assertEquals(0.25f, child.style.opacity, "own opacity survives unmultiplied")
    }

    // ---- projection: containers carry compositing alpha ----------------------

    @Test
    fun `container renderables carry their node opacity`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(opacity = 0.8f)) {
                    g(style = Style(opacity = 0.5f)) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        assertCloseTo(0.8f, root.opacity, message = "root svg opacity rides the root Container")
        val g = assertIs<Container>(root.children.single())
        assertCloseTo(0.5f, g.opacity, message = "g opacity rides its Container")
    }

    @Test
    fun `container with unset opacity carries 1`() {
        val doc =
            Build.document {
                svg(viewBox = null) { g { circle(cx = 0f, cy = 0f, r = 1f) } }
            }
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        assertEquals(1f, root.opacity)
        assertEquals(1f, assertIs<Container>(root.children.single()).opacity)
    }

    // ---- projection: leaf hybrid rule ----------------------------------------

    private fun projectLeaf(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, style = style) }
            }
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        return assertIs<PathLike>(root.children.single())
    }

    @Test
    fun `fill-only leaf folds element opacity into fill alpha`() {
        val leaf =
            projectLeaf(
                Style(
                    fill = Paint.Solid(TestColors.RED),
                    stroke = Paint.None,
                    fillOpacity = 0.5f,
                    opacity = 0.5f,
                ),
            )
        assertEquals(1f, leaf.opacity, "single-paint leaf needs no layer")
        val fill = assertIs<ResolvedPaint.Solid>(leaf.fill)
        assertCloseTo(0.25f, fill.color.a, message = "fillOpacity × opacity folded exactly")
    }

    @Test
    fun `stroke-only leaf folds element opacity into stroke alpha`() {
        val leaf =
            projectLeaf(
                Style(
                    fill = Paint.None,
                    stroke = Paint.Solid(TestColors.RED),
                    strokeWidth = 1f,
                    strokeOpacity = 0.5f,
                    opacity = 0.5f,
                ),
            )
        assertEquals(1f, leaf.opacity, "single-paint leaf needs no layer")
        val stroke = assertNotNull(leaf.stroke)
        val paint = assertIs<ResolvedPaint.Solid>(stroke.paint)
        assertCloseTo(0.25f, paint.color.a, message = "strokeOpacity × opacity folded exactly")
    }

    @Test
    fun `filled and stroked leaf at partial opacity defers to renderable opacity`() {
        val leaf =
            projectLeaf(
                Style(
                    fill = Paint.Solid(TestColors.BLUE),
                    stroke = Paint.Solid(TestColors.RED),
                    strokeWidth = 1f,
                    fillOpacity = 0.5f,
                    strokeOpacity = 0.5f,
                    opacity = 0.5f,
                ),
            )
        assertCloseTo(0.5f, leaf.opacity, message = "element opacity becomes the layer alpha")
        val fill = assertIs<ResolvedPaint.Solid>(leaf.fill)
        assertCloseTo(0.5f, fill.color.a, message = "fill alpha = fillOpacity only, NOT × opacity")
        val stroke = assertNotNull(leaf.stroke)
        val strokePaint = assertIs<ResolvedPaint.Solid>(stroke.paint)
        assertCloseTo(0.5f, strokePaint.color.a, message = "stroke alpha = strokeOpacity only, NOT × opacity")
    }

    @Test
    fun `filled and stroked leaf at full opacity stays folded`() {
        val leaf =
            projectLeaf(
                Style(
                    fill = Paint.Solid(TestColors.BLUE),
                    stroke = Paint.Solid(TestColors.RED),
                    strokeWidth = 1f,
                    fillOpacity = 0.5f,
                    strokeOpacity = 0.25f,
                    opacity = 1f,
                ),
            )
        assertEquals(1f, leaf.opacity)
        val fill = assertIs<ResolvedPaint.Solid>(leaf.fill)
        assertCloseTo(0.5f, fill.color.a)
        val stroke = assertNotNull(leaf.stroke)
        assertCloseTo(0.25f, assertIs<ResolvedPaint.Solid>(stroke.paint).color.a)
    }

    @Test
    fun `gradient paints participate in the hybrid rule`() {
        // Both paints, one a gradient: opacity must NOT fold into the
        // gradient's alpha (the leaf composites as one layer instead).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        linearGradient(id = "grad") {
                            stop(0f, Color.Resolved(1f, 0f, 0f, 1f))
                            stop(1f, Color.Resolved(0f, 0f, 1f, 1f))
                        }
                    }
                    circle(
                        cx = 0f,
                        cy = 0f,
                        r = 1f,
                        style =
                            Style(
                                fill = Paint.Ref("grad"),
                                stroke = Paint.Solid(TestColors.RED),
                                strokeWidth = 1f,
                                fillOpacity = 0.5f,
                                opacity = 0.5f,
                            ),
                    )
                }
            }
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())
        assertCloseTo(0.5f, leaf.opacity)
        val fill = assertIs<ResolvedPaint.Linear>(leaf.fill)
        assertCloseTo(0.5f, fill.alpha, message = "gradient alpha = fillOpacity only")
    }

    // ---- toCanvas preserves compositing alpha --------------------------------

    @Test
    fun `toCanvas preserves container opacity while refitting ctm`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(opacity = 0.5f)) {
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        val tree = pg(doc, { false }, null, NoopIssueSink)
        val fitted = RootFitToCanvas()(tree, Affine.scale(2f, 2f))
        val root = assertIs<Container>(fitted.single())
        assertCloseTo(0.5f, root.opacity, message = "fit must not disturb compositing alpha")
        assertEquals(Affine.scale(2f, 2f) * tree.single().ctm, root.ctm)
    }
}
