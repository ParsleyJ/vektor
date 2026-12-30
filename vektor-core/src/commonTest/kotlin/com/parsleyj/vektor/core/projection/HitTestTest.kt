package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.arcTo
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.cubicTo
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HitTestTest {
    private val solid = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
    private val stroked = Style(stroke = solid, strokeWidth = 10f, fill = Paint.None)

    @Test
    fun `overlapping rects let the later sibling win`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
                rect(x = 5f, y = 5f, width = 10f, height = 10f, style = Style(fill = solid))
            }
        val first = doc.root.children[0].nodeId
        val second = doc.root.children[1].nodeId
        assertEquals(second, hitAt(doc, 7f, 7f))
        assertEquals(first, hitAt(doc, 2f, 2f))
        assertNull(hitAt(doc, 30f, 30f))
    }

    @Test
    fun `an element in very large units is hit`() {
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.scale(1e-5f, 1e-5f)) {
                    rect(x = 0f, y = 0f, width = 1_000_000f, height = 1_000_000f, style = Style(fill = solid))
                }
            }
        assertEquals(assertIs<SvgG>(doc.root.children[0]).children[0].nodeId, hitAt(doc, 7f, 7f))
        assertNull(hitAt(doc, 11f, 7f))
    }

    @Test
    fun `hitTestAll lists every leaf under the point topmost first`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid))
                rect(x = 2f, y = 2f, width = 10f, height = 10f, style = Style(fill = solid))
                rect(x = 4f, y = 4f, width = 10f, height = 10f, style = Style(fill = solid))
            }
        val ids = doc.root.children.map { it.nodeId }
        val hits = VektorPipeline.renderTree(doc).hitTestAll(Point(5f, 5f))
        assertEquals(listOf(ids[2], ids[1], ids[0]), hits)
    }

    @Test
    fun `translate and scale on a group and a node map the point into local space`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.translate(10f, 20f)) {
                    leaf =
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid), transform = Affine.scale(2f, 2f))
                            .nodeId
                }
            }
        assertEquals(checkNotNull(leaf), hitAt(doc, 25f, 35f))
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `rotation on a group moves the hit region`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.rotate(90f)) {
                    leaf = rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid)).nodeId
                }
            }
        assertEquals(checkNotNull(leaf), hitAt(doc, -5f, 5f))
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `nonzero fills the donut hole when both subpaths wind the same way`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid, fillRule = FillRule.NonZero)) {
                    moveTo(0f, 0f)
                    lineTo(30f, 0f)
                    lineTo(30f, 30f)
                    lineTo(0f, 30f)
                    close()
                    moveTo(10f, 10f)
                    lineTo(20f, 10f)
                    lineTo(20f, 20f)
                    lineTo(10f, 20f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(leaf, hitAt(doc, 15f, 15f))
        assertEquals(leaf, hitAt(doc, 5f, 5f))
    }

    @Test
    fun `evenodd leaves the donut hole unhit`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid, fillRule = FillRule.EvenOdd)) {
                    moveTo(0f, 0f)
                    lineTo(30f, 0f)
                    lineTo(30f, 30f)
                    lineTo(0f, 30f)
                    close()
                    moveTo(10f, 10f)
                    lineTo(20f, 10f)
                    lineTo(20f, 20f)
                    lineTo(10f, 20f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertNull(hitAt(doc, 15f, 15f))
        assertEquals(leaf, hitAt(doc, 5f, 5f))
    }

    @Test
    fun `stroke-only path hits within half its width of the line and misses beyond`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = stroked) {
                    moveTo(0f, 0f)
                    lineTo(100f, 0f)
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(leaf, hitAt(doc, 50f, 4f))
        assertNull(hitAt(doc, 50f, 8f))
    }

    @Test
    fun `a leaf with no fill and no stroke is never hit`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = Paint.None))
            }
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `a hidden leaf is not hit`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid, visibility = Visibility.Hidden))
            }
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `a clip excludes a point inside the shape but outside the clip`() {
        val doc =
            svgDoc(viewBox = null) {
                clipPath(id = "c") {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
                rect(
                    x = 0f,
                    y = 0f,
                    width = 20f,
                    height = 20f,
                    style = Style(fill = solid, clipPath = ClipPathValue.Ref("c")),
                )
            }
        val leaf = doc.root.children[1].nodeId
        assertEquals(leaf, hitAt(doc, 5f, 5f))
        assertNull(hitAt(doc, 15f, 15f))
    }

    @Test
    fun `nested groups return the innermost leaf`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.translate(50f, 0f)) {
                    g(transform = Affine.translate(0f, 50f)) {
                        leaf = rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid)).nodeId
                    }
                }
            }
        assertEquals(checkNotNull(leaf), hitAt(doc, 55f, 55f))
        assertNull(hitAt(doc, 5f, 5f))
    }

    @Test
    fun `a cubic segment bounds the filled region along its curve`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid)) {
                    moveTo(0f, 0f)
                    cubicTo(0f, 50f, 100f, 50f, 100f, 0f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(leaf, hitAt(doc, 50f, 30f))
        assertNull(hitAt(doc, 50f, 45f))
    }

    @Test
    fun `an arc segment hits on exactly one side of its chord`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid)) {
                    moveTo(0f, 0f)
                    arcTo(rx = 50f, ry = 50f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 100f, y = 0f)
                    close()
                }
            }
        val above = hitAt(doc, 50f, 25f)
        val below = hitAt(doc, 50f, -25f)
        assertTrue((above == null) != (below == null), "exactly one side of the chord holds the half-disc")
    }

    @Test
    fun `an empty tree hits nothing`() {
        assertNull(emptyList<Renderable>().hitTest(Point(0f, 0f)))
        assertTrue(emptyList<Renderable>().hitTestAll(Point(0f, 0f)).isEmpty())
    }

    private fun hitAt(
        doc: SvgDocument,
        x: Float,
        y: Float,
    ): NodeId? = VektorPipeline.renderTree(doc).hitTest(Point(x, y))
}
