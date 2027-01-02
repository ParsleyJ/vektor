package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `shape-rendering`.
 *
 * `shape-rendering` IS inherited — a parent's `shape-rendering:crispEdges`
 * propagates to children through the cascade. A descendant can override it
 * back to [ShapeRendering.GeometricPrecision]. These tests verify the cascade
 * contract only; render-honoring is not yet implemented.
 */
class ShapeRenderingCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `shape-rendering is inherited so a child under a crispEdges parent resolves to crispEdges`() {
        // An intermediate <g> with shapeRendering=CrispEdges (from keyword "optimizeSpeed")
        // MUST push that value onto children via cascade. After cascade the child SvgRect's
        // style.shapeRendering must be CrispEdges, not null.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(shapeRendering = ShapeRendering.CrispEdges)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style())
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val gNode = assertIs<SvgG>(value = out.root.children.single())
        val child = assertIs<SvgRect>(value = gNode.children.single())
        assertEquals(
            expected = ShapeRendering.CrispEdges,
            actual = child.style.shapeRendering,
            message =
                "shape-rendering must inherit: child SvgRect.style.shapeRendering must be CrispEdges after " +
                    "cascade (parent <g> was CrispEdges, child had no own value); got ${child.style.shapeRendering}",
        )
    }

    @Test
    fun `a child with its own shape-rendering overrides an inherited ancestor`() {
        // A child <rect> that explicitly sets shapeRendering=GeometricPrecision wins over
        // a CrispEdges parent <g>. The intermediate <g> has no own value and must therefore
        // have inherited CrispEdges from the grandparent <svg>.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(shapeRendering = ShapeRendering.CrispEdges)) {
                    g {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            style = Style(shapeRendering = ShapeRendering.GeometricPrecision),
                        )
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        // The intermediate <g> has no own shapeRendering → it must inherit CrispEdges from
        // the parent <svg>.  If cascade doesn't propagate shapeRendering this assertion fails
        // (null ≠ CrispEdges), proving the cascade line is missing.
        val gNode = assertIs<SvgG>(value = out.root.children.single())
        assertEquals(
            expected = ShapeRendering.CrispEdges,
            actual = gNode.style.shapeRendering,
            message =
                "<g> with no own shape-rendering must inherit CrispEdges from its parent <svg>; " +
                    "got ${gNode.style.shapeRendering}",
        )
        // The <rect> has its own GeometricPrecision — it must survive the cascade unchanged.
        val rectNode = assertIs<SvgRect>(value = gNode.children.single())
        assertEquals(
            expected = ShapeRendering.GeometricPrecision,
            actual = rectNode.style.shapeRendering,
            message =
                "<rect> with explicit shapeRendering=GeometricPrecision must keep GeometricPrecision " +
                    "after cascade; got ${rectNode.style.shapeRendering}",
        )
    }
}
