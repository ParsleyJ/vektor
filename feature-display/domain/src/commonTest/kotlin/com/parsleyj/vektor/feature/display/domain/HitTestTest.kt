package com.parsleyj.vektor.feature.display.domain

import com.parsleyj.vektor.build.arcTo
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.cubicTo
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HitTestTest {
    private val solid = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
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
        assertEquals(expected = second, actual = hitAt(doc = doc, x = 7f, y = 7f))
        assertEquals(expected = first, actual = hitAt(doc = doc, x = 2f, y = 2f))
        assertNull(actual = hitAt(doc = doc, x = 30f, y = 30f))
    }

    @Test
    fun `an element in very large units is hit`() {
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.scale(sx = 1e-5f, sy = 1e-5f)) {
                    rect(x = 0f, y = 0f, width = 1_000_000f, height = 1_000_000f, style = Style(fill = solid))
                }
            }
        assertEquals(
            expected = assertIs<SvgG>(value = doc.root.children[0]).children[0].nodeId,
            actual = hitAt(doc = doc, x = 7f, y = 7f),
        )
        assertNull(actual = hitAt(doc = doc, x = 11f, y = 7f))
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
        val hits = ProjectAssembly.pipeline().renderTree(document = doc).hitTestAll(point = Point(x = 5f, y = 5f))
        assertEquals(expected = listOf(ids[2], ids[1], ids[0]), actual = hits)
    }

    @Test
    fun `translate and scale on a group and a node map the point into local space`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.translate(tx = 10f, ty = 20f)) {
                    leaf =
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            style = Style(fill = solid),
                            transform = Affine.scale(sx = 2f, sy = 2f),
                        ).nodeId
                }
            }
        assertEquals(expected = checkNotNull(value = leaf), actual = hitAt(doc = doc, x = 25f, y = 35f))
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `rotation on a group moves the hit region`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.rotate(radians = 90f)) {
                    leaf = rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid)).nodeId
                }
            }
        assertEquals(expected = checkNotNull(value = leaf), actual = hitAt(doc = doc, x = -5f, y = 5f))
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `nonzero fills the donut hole when both subpaths wind the same way`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid, fillRule = FillRule.NonZero)) {
                    moveTo(x = 0f, y = 0f)
                    lineTo(x = 30f, y = 0f)
                    lineTo(x = 30f, y = 30f)
                    lineTo(x = 0f, y = 30f)
                    close()
                    moveTo(x = 10f, y = 10f)
                    lineTo(x = 20f, y = 10f)
                    lineTo(x = 20f, y = 20f)
                    lineTo(x = 10f, y = 20f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 15f, y = 15f))
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `evenodd leaves the donut hole unhit`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid, fillRule = FillRule.EvenOdd)) {
                    moveTo(x = 0f, y = 0f)
                    lineTo(x = 30f, y = 0f)
                    lineTo(x = 30f, y = 30f)
                    lineTo(x = 0f, y = 30f)
                    close()
                    moveTo(x = 10f, y = 10f)
                    lineTo(x = 20f, y = 10f)
                    lineTo(x = 20f, y = 20f)
                    lineTo(x = 10f, y = 20f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertNull(actual = hitAt(doc = doc, x = 15f, y = 15f))
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `stroke-only path hits within half its width of the line and misses beyond`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = stroked) {
                    moveTo(x = 0f, y = 0f)
                    lineTo(x = 100f, y = 0f)
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 50f, y = 4f))
        assertNull(actual = hitAt(doc = doc, x = 50f, y = 8f))
    }

    @Test
    fun `a leaf with no fill and no stroke is never hit`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = Paint.None))
            }
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `a hidden leaf is not hit`() {
        val doc =
            svgDoc(viewBox = null) {
                rect(
                    x = 0f,
                    y = 0f,
                    width = 10f,
                    height = 10f,
                    style = Style(fill = solid, visibility = Visibility.Hidden),
                )
            }
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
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
                    style = Style(fill = solid, clipPath = ClipPathValue.Ref(id = "c")),
                )
            }
        val leaf = doc.root.children[1].nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 5f, y = 5f))
        assertNull(actual = hitAt(doc = doc, x = 15f, y = 15f))
    }

    @Test
    fun `nested groups return the innermost leaf`() {
        var leaf: NodeId? = null
        val doc =
            svgDoc(viewBox = null) {
                g(transform = Affine.translate(tx = 50f, ty = 0f)) {
                    g(transform = Affine.translate(tx = 0f, ty = 50f)) {
                        leaf = rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(fill = solid)).nodeId
                    }
                }
            }
        assertEquals(expected = checkNotNull(value = leaf), actual = hitAt(doc = doc, x = 55f, y = 55f))
        assertNull(actual = hitAt(doc = doc, x = 5f, y = 5f))
    }

    @Test
    fun `a cubic segment bounds the filled region along its curve`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid)) {
                    moveTo(x = 0f, y = 0f)
                    cubicTo(x1 = 0f, y1 = 50f, x2 = 100f, y2 = 50f, x = 100f, y = 0f)
                    close()
                }
            }
        val leaf = doc.root.children[0].nodeId
        assertEquals(expected = leaf, actual = hitAt(doc = doc, x = 50f, y = 30f))
        assertNull(actual = hitAt(doc = doc, x = 50f, y = 45f))
    }

    @Test
    fun `an arc segment hits on exactly one side of its chord`() {
        val doc =
            svgDoc(viewBox = null) {
                path(style = Style(fill = solid)) {
                    moveTo(x = 0f, y = 0f)
                    arcTo(rx = 50f, ry = 50f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 100f, y = 0f)
                    close()
                }
            }
        val above = hitAt(doc = doc, x = 50f, y = 25f)
        val below = hitAt(doc = doc, x = 50f, y = -25f)
        assertTrue(
            actual = (above == null) != (below == null),
            message = "exactly one side of the chord holds the half-disc",
        )
    }

    @Test
    fun `an empty tree hits nothing`() {
        assertNull(actual = emptyList<Renderable>().hitTest(point = Point(x = 0f, y = 0f)))
        assertTrue(actual = emptyList<Renderable>().hitTestAll(point = Point(x = 0f, y = 0f)).isEmpty())
    }

    private fun hitAt(
        doc: SvgDocument,
        x: Float,
        y: Float,
    ): NodeId? = ProjectAssembly.pipeline().renderTree(document = doc).hitTest(point = Point(x = x, y = y))
}
