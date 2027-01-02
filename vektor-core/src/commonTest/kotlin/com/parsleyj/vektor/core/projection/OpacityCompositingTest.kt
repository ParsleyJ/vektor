package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.fail
import com.parsleyj.vektor.build.document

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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        assertEquals(expected = 0.5f, actual = g.style.opacity, message = "g keeps its own opacity, no parent product")
        val child = stylable(node = g.children.single())
        assertEquals(
            expected = 1f,
            actual = child.style.opacity,
            message = "unset leaf opacity resolves to 1, not the ancestors' product",
        )
    }

    // ---- cascade: opacity is not inherited, not baked -----------------------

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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val child = stylable(node = g.children.single())
        assertEquals(expected = 0.25f, actual = child.style.opacity, message = "own opacity survives unmultiplied")
    }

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
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertCloseTo(expected = 0.8f, actual = root.opacity, message = "root svg opacity rides the root Container")
        val g = assertIs<Container>(value = root.children.single())
        assertCloseTo(expected = 0.5f, actual = g.opacity, message = "g opacity rides its Container")
    }

    // ---- projection: containers carry compositing alpha ----------------------

    @Test
    fun `container with unset opacity carries 1`() {
        val doc =
            Build.document {
                svg(viewBox = null) { g { circle(cx = 0f, cy = 0f, r = 1f) } }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(expected = 1f, actual = root.opacity)
        assertEquals(expected = 1f, actual = assertIs<Container>(value = root.children.single()).opacity)
    }

    @Test
    fun `fill-only leaf folds element opacity into fill alpha`() {
        val leaf =
            projectLeaf(
                style =
                    Style(
                        fill = Paint.Solid(color = TestColors.RED),
                        stroke = Paint.None,
                        fillOpacity = 0.5f,
                        opacity = 0.5f,
                    ),
            )
        assertEquals(expected = 1f, actual = leaf.opacity, message = "single-paint leaf needs no layer")
        val fill = assertIs<ResolvedPaint.Solid>(value = leaf.fill)
        assertCloseTo(expected = 0.25f, actual = fill.color.a, message = "fillOpacity × opacity folded exactly")
    }

    // ---- projection: leaf hybrid rule ----------------------------------------

    @Test
    fun `stroke-only leaf folds element opacity into stroke alpha`() {
        val leaf =
            projectLeaf(
                style =
                    Style(
                        fill = Paint.None,
                        stroke = Paint.Solid(color = TestColors.RED),
                        strokeWidth = 1f,
                        strokeOpacity = 0.5f,
                        opacity = 0.5f,
                    ),
            )
        assertEquals(expected = 1f, actual = leaf.opacity, message = "single-paint leaf needs no layer")
        val stroke = assertNotNull(actual = leaf.stroke)
        val paint = assertIs<ResolvedPaint.Solid>(value = stroke.paint)
        assertCloseTo(expected = 0.25f, actual = paint.color.a, message = "strokeOpacity × opacity folded exactly")
    }

    @Test
    fun `filled and stroked leaf at partial opacity defers to renderable opacity`() {
        val leaf =
            projectLeaf(
                style =
                    Style(
                        fill = Paint.Solid(color = TestColors.BLUE),
                        stroke = Paint.Solid(color = TestColors.RED),
                        strokeWidth = 1f,
                        fillOpacity = 0.5f,
                        strokeOpacity = 0.5f,
                        opacity = 0.5f,
                    ),
            )
        assertCloseTo(expected = 0.5f, actual = leaf.opacity, message = "element opacity becomes the layer alpha")
        val fill = assertIs<ResolvedPaint.Solid>(value = leaf.fill)
        assertCloseTo(expected = 0.5f, actual = fill.color.a, message = "fill alpha = fillOpacity only, NOT × opacity")
        val stroke = assertNotNull(actual = leaf.stroke)
        val strokePaint = assertIs<ResolvedPaint.Solid>(value = stroke.paint)
        assertCloseTo(
            expected = 0.5f,
            actual = strokePaint.color.a,
            message = "stroke alpha = strokeOpacity only, NOT × opacity",
        )
    }

    @Test
    fun `filled and stroked leaf at full opacity stays folded`() {
        val leaf =
            projectLeaf(
                style =
                    Style(
                        fill = Paint.Solid(color = TestColors.BLUE),
                        stroke = Paint.Solid(color = TestColors.RED),
                        strokeWidth = 1f,
                        fillOpacity = 0.5f,
                        strokeOpacity = 0.25f,
                        opacity = 1f,
                    ),
            )
        assertEquals(expected = 1f, actual = leaf.opacity)
        val fill = assertIs<ResolvedPaint.Solid>(value = leaf.fill)
        assertCloseTo(expected = 0.5f, actual = fill.color.a)
        val stroke = assertNotNull(actual = leaf.stroke)
        assertCloseTo(expected = 0.25f, actual = assertIs<ResolvedPaint.Solid>(value = stroke.paint).color.a)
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
                            stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
                            stop(offset = 1f, color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))
                        }
                    }
                    circle(
                        cx = 0f,
                        cy = 0f,
                        r = 1f,
                        style =
                            Style(
                                fill = Paint.Ref(id = "grad"),
                                stroke = Paint.Solid(color = TestColors.RED),
                                strokeWidth = 1f,
                                fillOpacity = 0.5f,
                                opacity = 0.5f,
                            ),
                    )
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val leaf = assertIs<PathLike>(value = root.children.single())
        assertCloseTo(expected = 0.5f, actual = leaf.opacity)
        val fill = assertIs<ResolvedPaint.Linear>(value = leaf.fill)
        assertCloseTo(expected = 0.5f, actual = fill.alpha, message = "gradient alpha = fillOpacity only")
    }

    @Test
    fun `toCanvas preserves container opacity while refitting ctm`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(opacity = 0.5f)) {
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        val tree = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        val fitted = RootFitToCanvas()(tree = tree, fit = Affine.scale(sx = 2f, sy = 2f))
        val root = assertIs<Container>(value = fitted.single())
        assertCloseTo(expected = 0.5f, actual = root.opacity, message = "fit must not disturb compositing alpha")
        assertEquals(expected = Affine.scale(sx = 2f, sy = 2f) * tree.single().ctm, actual = root.ctm)
    }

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
            -> fail(message = "expected a stylable node, got ${node::class.simpleName}")
        }

    // ---- toCanvas preserves compositing alpha --------------------------------

    private fun projectLeaf(style: Style): PathLike {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, style = style) }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        return assertIs<PathLike>(value = root.children.single())
    }
}
