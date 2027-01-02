package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Contracts for the `<g>` group container ([SvgG]): DSL
 * construction, nested projection to [Renderable.Container]s with
 * node-LOCAL ctms (the renderer nests them — there is no accumulated
 * CTM in the projected tree), style inheritance THROUGH the group, and
 * mutation reachability inside groups.
 */
class GContainerTest {
    private val pg = BasicShapesProjectGeometry()
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `dsl builds a g with transform style and children`() {
        val t = Affine.translate(tx = 10f, ty = 0f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = t, style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                        rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    }
                }
            }
        val g = assertIs<SvgG>(value = doc.root.children.single())
        assertEquals(expected = t, actual = g.transform)
        assertEquals(expected = Paint.Solid(color = TestColors.RED), actual = g.style.fill)
        assertEquals(expected = 2, actual = g.children.size)
        assertIs<SvgCircle>(value = g.children[0])
        assertIs<SvgRect>(value = g.children[1])
    }

    // ---- Build DSL --------------------------------------------------------

    @Test
    fun `dsl g returns the node for id capture`() {
        var captured: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    captured = g { circle(cx = 0f, cy = 0f, r = 1f) }
                }
            }
        val g = assertIs<SvgG>(value = doc.root.children.single())
        assertEquals(expected = g.nodeId, actual = captured?.nodeId)
    }

    @Test
    fun `nested g projects to nested containers with node-local ctms`() {
        val t10 = Affine.translate(tx = 10f, ty = 0f)
        val t20 = Affine.translate(tx = 20f, ty = 0f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = t10) {
                        g(transform = t20) {
                            circle(cx = 0f, cy = 0f, r = 1f)
                        }
                    }
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val outer = assertIs<Container>(value = root.children.single())
        assertEquals(expected = t10, actual = outer.ctm, message = "outer g carries its own transform only")
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(
            expected = t20,
            actual = inner.ctm,
            message = "inner g carries its own transform only — no accumulation",
        )
        val leaf = assertIs<PathLike>(value = inner.children.single())
        assertEquals(expected = Affine.identity(), actual = leaf.ctm, message = "untransformed leaf stays identity")
    }

    // ---- Projection -------------------------------------------------------

    @Test
    fun `container bounds union children mapped through their ctms`() {
        // circle r=1 at origin inside g translate(10): the g's bounds (in
        // the g's local frame... i.e. mapped through the CHILD's ctm only)
        // is the circle's AABB; the outer container maps the g's bounds
        // through the g's ctm: translate(10) -> [9, -1, 2, 2] at root.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = Affine.translate(tx = 10f, ty = 0f)) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val g = assertIs<Container>(value = root.children.single())
        assertEquals(
            expected = Rect(x = -1f, y = -1f, width = 2f, height = 2f),
            actual = g.bounds,
            message = "g bounds = child AABB in g-local frame",
        )
        assertEquals(
            expected = Rect(x = 9f, y = -1f, width = 2f, height = 2f),
            actual = root.bounds,
            message = "root bounds = g bounds mapped by g ctm",
        )
    }

    @Test
    fun `empty g projects to an empty container`() {
        val doc =
            Build.document {
                svg(viewBox = null) { g { } }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val g = assertIs<Container>(value = root.children.single())
        assertEquals(expected = 0, actual = g.children.size)
    }

    @Test
    fun `child inherits fill set on the g`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val child = stylable(node = g.children.single())
        assertEquals(expected = Paint.Solid(color = TestColors.RED), actual = child.style.fill)
    }

    // ---- Cascade through the group -----------------------------------------

    @Test
    fun `currentColor keeps its keyword across the g boundary`() {
        // color set on svg; fill=currentColor on a circle inside a g.
        // The circle keeps the keyword and cascades the svg's color, which
        // paint projection resolves it against.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = TestColors.RED)) {
                    g {
                        circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val child = stylable(node = g.children.single())
        assertEquals(expected = Paint.CurrentColor, actual = child.style.fill)
        assertEquals(expected = TestColors.RED, actual = child.style.color)
    }

    @Test
    fun `set reaches a node inside a nested g and preserves structure`() {
        var circleId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = Affine.translate(tx = 10f, ty = 0f)) {
                        g {
                            circleId = circle(cx = 0f, cy = 0f, r = 1f).nodeId
                        }
                    }
                }
            }
        val id = circleId ?: fail(message = "circle id not captured")
        val updated = doc.set(id = id, attr = SvgCircle.R, value = 42f)
        val outer = assertIs<SvgG>(value = updated.root.children.single())
        val inner = assertIs<SvgG>(value = outer.children.single())
        val circle = assertIs<SvgCircle>(value = inner.children.single())
        assertEquals(expected = 42f, actual = circle.r)
        assertEquals(expected = id, actual = circle.nodeId, message = "nodeId survives the rebuild")
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 0f),
            actual = outer.transform,
            message = "sibling fields survive the rebuild",
        )
    }

    // ---- Mutation API -------------------------------------------------------

    @Test
    fun `g transform is mutable via its lens`() {
        var gId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    gId = g { circle(cx = 0f, cy = 0f, r = 1f) }.nodeId
                }
            }
        val id = gId ?: fail(message = "g id not captured")
        val t = Affine.rotate(radians = 1f)
        val updated = doc.set(id = id, attr = Attributes.Transform, value = t)
        assertEquals(expected = t, actual = assertIs<SvgG>(value = updated.root.children.single()).transform)
    }

    /** Narrow to [SvgStylable] without a cast, per the sealed-hierarchy house rule. */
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
}
