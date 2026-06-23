package com.parsleyj.vektor.core

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.get
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BuildTest {
    @Test
    fun `Build circle mints a fresh NodeId per call`() {
        val a = Build.circle(cx = 0f, cy = 0f, r = 1f)
        val b = Build.circle(cx = 0f, cy = 0f, r = 1f)
        assertNotEquals(a.nodeId, b.nodeId)
    }

    @Test
    fun `Build circle stores its cx cy r style and transform`() {
        val style = Style(fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)))
        val xform = Affine.translate(5f, 5f)
        val c = Build.circle(cx = 10f, cy = 20f, r = 3f, style = style, transform = xform)
        assertEquals(10f, c.cx)
        assertEquals(20f, c.cy)
        assertEquals(3f, c.r)
        assertEquals(style, c.style)
        assertEquals(xform, c.transform)
    }

    @Test
    fun `Build svg wraps children`() {
        val child = Build.circle(0f, 0f, 1f)
        val svg = Build.svg(viewBox = Rect(0f, 0f, 100f, 100f), children = persistentListOf(child))
        assertEquals(1, svg.children.size)
        assertSame(child, svg.children[0])
    }

    @Test
    fun `Build document with explicit root wraps it`() {
        val child = Build.circle(1f, 2f, 3f)
        val root = Build.svg(viewBox = null, children = persistentListOf(child))
        val doc = Build.document(root)
        assertSame(root, doc.root)
        // The child is reachable via the index built by document(root).
        assertSame(child, doc.findById(child.nodeId))
    }

    @Test
    fun `Build document DSL block produces an indexed document`() {
        lateinit var circleNode: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    circleNode = circle(cx = 100f, cy = 100f, r = 25f)
                }
            }
        assertEquals(Rect(0f, 0f, 200f, 200f), doc.root.viewBox)
        assertEquals(1, doc.root.children.size)
        assertSame(circleNode, doc.findById(circleNode.nodeId))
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
        assertEquals(listOf(a.nodeId, b.nodeId, c.nodeId), doc.root.children.map { it.nodeId })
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
        assertTrue(c != null)
        // doc.set must work against the returned NodeId end-to-end.
        val updated = doc.set(c.nodeId, SvgCircle.R, 9f)
        assertEquals(9f, updated.get(c.nodeId, SvgCircle.R))
    }

    @Test
    fun `findById on a DSL-built doc returns null for foreign NodeIds`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        assertNull(doc.findById(NodeId.mint()))
    }
}
