package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.fail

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
        val t = Affine.translate(10f, 0f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = t, style = Style(fill = Paint.Solid(TestColors.RED))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                        rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    }
                }
            }
        val g = assertIs<SvgG>(doc.root.children.single())
        assertEquals(t, g.transform)
        assertEquals(Paint.Solid(TestColors.RED), g.style.fill)
        assertEquals(2, g.children.size)
        assertIs<SvgCircle>(g.children[0])
        assertIs<SvgRect>(g.children[1])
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
        val g = assertIs<SvgG>(doc.root.children.single())
        assertEquals(g.nodeId, captured?.nodeId)
    }

    @Test
    fun `nested g projects to nested containers with node-local ctms`() {
        val t10 = Affine.translate(10f, 0f)
        val t20 = Affine.translate(20f, 0f)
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
        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val outer = assertIs<Container>(root.children.single())
        assertEquals(t10, outer.ctm, "outer g carries its own transform only")
        val inner = assertIs<Container>(outer.children.single())
        assertEquals(t20, inner.ctm, "inner g carries its own transform only — no accumulation")
        val leaf = assertIs<PathLike>(inner.children.single())
        assertEquals(Affine.identity(), leaf.ctm, "untransformed leaf stays identity")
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
                    g(transform = Affine.translate(10f, 0f)) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val g = assertIs<Container>(root.children.single())
        assertEquals(Rect(-1f, -1f, 2f, 2f), g.bounds, "g bounds = child AABB in g-local frame")
        assertEquals(Rect(9f, -1f, 2f, 2f), root.bounds, "root bounds = g bounds mapped by g ctm")
    }

    @Test
    fun `empty g projects to an empty container`() {
        val doc =
            Build.document {
                svg(viewBox = null) { g { } }
            }
        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val g = assertIs<Container>(root.children.single())
        assertEquals(0, g.children.size)
    }

    @Test
    fun `child inherits fill set on the g`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(fill = Paint.Solid(TestColors.RED))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val child = stylable(g.children.single())
        assertEquals(Paint.Solid(TestColors.RED), child.style.fill)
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
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val child = stylable(g.children.single())
        assertEquals(Paint.CurrentColor, child.style.fill)
        assertEquals(TestColors.RED, child.style.color)
    }

    @Test
    fun `set reaches a node inside a nested g and preserves structure`() {
        var circleId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(transform = Affine.translate(10f, 0f)) {
                        g {
                            circleId = circle(cx = 0f, cy = 0f, r = 1f).nodeId
                        }
                    }
                }
            }
        val id = circleId ?: fail("circle id not captured")
        val updated = doc.set(id, SvgCircle.R, 42f)
        val outer = assertIs<SvgG>(updated.root.children.single())
        val inner = assertIs<SvgG>(outer.children.single())
        val circle = assertIs<SvgCircle>(inner.children.single())
        assertEquals(42f, circle.r)
        assertEquals(id, circle.nodeId, "nodeId survives the rebuild")
        assertEquals(
            Affine.translate(10f, 0f),
            outer.transform,
            "sibling fields survive the rebuild",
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
        val id = gId ?: fail("g id not captured")
        val t = Affine.rotate(1f)
        val updated = doc.set(id, Attributes.Transform, t)
        assertEquals(t, assertIs<SvgG>(updated.root.children.single()).transform)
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
            -> fail("expected a stylable node, got ${node::class.simpleName}")
        }
}
