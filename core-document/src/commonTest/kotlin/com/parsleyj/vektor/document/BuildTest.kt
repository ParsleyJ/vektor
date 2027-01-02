package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

class BuildTest {
    @Test
    fun `Build circle mints a fresh NodeId per call`() {
        val a = Build.circle(cx = 0f, cy = 0f, r = 1f)
        val b = Build.circle(cx = 0f, cy = 0f, r = 1f)
        assertNotEquals(illegal = a.nodeId, actual = b.nodeId)
    }

    @Test
    fun `Build circle stores its cx cy r style and transform`() {
        val style = Style(fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)))
        val xform = Affine.translate(tx = 5f, ty = 5f)
        val c = Build.circle(cx = 10f, cy = 20f, r = 3f, style = style, transform = xform)
        assertEquals(expected = 10f, actual = c.cx)
        assertEquals(expected = 20f, actual = c.cy)
        assertEquals(expected = 3f, actual = c.r)
        assertEquals(expected = style, actual = c.style)
        assertEquals(expected = xform, actual = c.transform)
    }

    @Test
    fun `Build svg wraps children`() {
        val child = Build.circle(cx = 0f, cy = 0f, r = 1f)
        val svg =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                children = persistentListOf(child),
            )
        assertEquals(expected = 1, actual = svg.children.size)
        assertSame(expected = child, actual = svg.children[0])
    }

    @Test
    fun `Build document with explicit root wraps it`() {
        val child = Build.circle(cx = 1f, cy = 2f, r = 3f)
        val root = Build.svg(viewBox = null, children = persistentListOf(child))
        val doc = Build.document(root = root)
        assertSame(expected = root, actual = doc.root)
        // The child is reachable via the index built by document(root).
        assertSame(expected = child, actual = doc.findById(id = child.nodeId))
    }

    @Test
    fun `Build document DSL block produces an indexed document`() {
        lateinit var circleNode: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f)) {
                    circleNode = circle(cx = 100f, cy = 100f, r = 25f)
                }
            }
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 200f, height = 200f), actual = doc.root.viewBox)
        assertEquals(expected = 1, actual = doc.root.children.size)
        assertSame(expected = circleNode, actual = doc.findById(id = circleNode.nodeId))
    }

    @Test
    fun `Build document DSL block holds many children in insertion order`() {
        lateinit var a: SvgCircle
        lateinit var b: SvgCircle
        lateinit var c: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    a = circle(cx = 1f, cy = 0f, r = 1f)
                    b = circle(cx = 2f, cy = 0f, r = 1f)
                    c = circle(cx = 3f, cy = 0f, r = 1f)
                }
            }
        assertEquals(expected = listOf(a.nodeId, b.nodeId, c.nodeId), actual = doc.root.children.map { it.nodeId })
    }

    @Test
    fun `Build document DSL block missing svg call throws`() {
        assertFailsWith<IllegalArgumentException> {
            Build.document {
                // no svg(...) call
            }
        }
    }

    @Test
    fun `Build document DSL block with double svg call throws`() {
        assertFailsWith<IllegalStateException> {
            Build.document {
                svg(viewBox = null) {}
                svg(viewBox = null) {}
            }
        }
    }

    @Test
    fun `DSL circle inside svg block returns the node and registers it`() {
        var captured: SvgCircle? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    captured = circle(cx = 5f, cy = 6f, r = 7f)
                }
            }
        val c = captured
        assertTrue(actual = c != null)
        // doc.set must work against the returned NodeId end-to-end.
        val updated = doc.set(id = c.nodeId, attr = SvgCircle.R, value = 9f)
        assertEquals(expected = 9f, actual = updated.get(id = c.nodeId, attr = SvgCircle.R))
    }

    @Test
    fun `findById on a DSL-built doc returns null for foreign NodeIds`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        assertNull(actual = doc.findById(id = NodeId.mint()))
    }
}
