package com.parsleyj.vektor.core

import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class SvgNodeTest {
    private fun makeCircle(
        cx: Float = 0f,
        cy: Float = 0f,
        r: Float = 1f,
        fill: Paint? = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
        transform: Affine = Affine.identity(),
    ): SvgCircle = SvgCircle(NodeId.mint(), cx, cy, r, Style(fill = fill), transform)

    @Test
    fun `SvgCircle stores its fields`() {
        val fill = Paint.Solid(Color.Resolved(0f, 1f, 0f, 1f))
        val c = makeCircle(cx = 10f, cy = 20f, r = 5f, fill = fill)
        assertEquals(10f, c.cx)
        assertEquals(20f, c.cy)
        assertEquals(5f, c.r)
        assertEquals<Paint?>(fill, c.style.fill)
    }

    @Test
    fun `SvgCircle transform defaults to identity`() {
        val c = makeCircle()
        assertEquals(Affine.identity(), c.transform)
    }

    @Test
    fun `SvgCircle is an SvgNode but not an SvgContainer`() {
        val c: SvgNode = makeCircle()
        assertTrue(c !is SvgContainer)
    }

    @Test
    fun `SvgSvg is an SvgContainer`() {
        val svg: SvgNode =
            SvgSvg(
                nodeId = NodeId.mint(),
                viewBox = Rect(0f, 0f, 100f, 100f),
                children = persistentListOf(),
            )
        assertTrue(svg is SvgContainer)
        assertTrue(svg is SvgSvg)
    }

    @Test
    fun `SvgSvg holds children in insertion order`() {
        val a = makeCircle(cx = 1f)
        val b = makeCircle(cx = 2f)
        val svg =
            SvgSvg(
                nodeId = NodeId.mint(),
                viewBox = null,
                children = persistentListOf(a, b),
            )
        assertEquals(2, svg.children.size)
        assertEquals(a, svg.children[0])
        assertEquals(b, svg.children[1])
    }

    @Test
    fun `SvgCircle Cx attribute reads and copy-writes preserving NodeId`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        assertEquals(1f, SvgCircle.Cx.get(c))

        // .set returns a new instance...
        val updated = SvgCircle.Cx.set(c, 42f)
        assertNotSame(c, updated)
        assertEquals(42f, updated.cx)

        // ...with every other field preserved...
        assertEquals(c.cy, updated.cy)
        assertEquals(c.r, updated.r)
        assertEquals(c.style, updated.style)
        assertEquals(c.transform, updated.transform)

        // ...and the same NodeId.
        assertEquals(c.nodeId, updated.nodeId)
    }

    @Test
    fun `SvgCircle every attribute round-trips through get and set`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        val fill2 = Paint.Solid(Color.Resolved(0.5f, 0.5f, 0.5f, 1f))
        val xform2 = Affine.translate(10f, 20f)

        assertEquals(99f, SvgCircle.Cx.set(c, 99f).cx)
        assertEquals(99f, SvgCircle.Cy.set(c, 99f).cy)
        assertEquals(99f, SvgCircle.R.set(c, 99f).r)
        assertEquals<Paint?>(
            fill2,
            SvgCircle.Fill
                .set(c, fill2)
                .style.fill,
        )
        assertEquals(xform2, SvgCircle.Transform.set(c, xform2).transform)
    }

    @Test
    fun `SvgSvg ViewBox attribute round-trips`() {
        val svg = SvgSvg(NodeId.mint(), viewBox = null, children = persistentListOf())
        val box = Rect(0f, 0f, 200f, 200f)
        val updated = SvgSvg.ViewBox.set(svg, box)
        assertEquals(box, updated.viewBox)
        assertEquals(svg.nodeId, updated.nodeId)
    }

    @Test
    fun `NodeId mint produces unique values`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertNotSame(a, b)
        assertTrue(a != b)
    }

    @Test
    fun `SvgCircle copy preserves attribute behavior across multiple set chains`() {
        val c0 = makeCircle(cx = 0f, cy = 0f, r = 1f)
        val c1 = SvgCircle.Cx.set(c0, 5f)
        val c2 = SvgCircle.Cy.set(c1, 7f)
        val c3 = SvgCircle.R.set(c2, 9f)
        assertEquals(5f, c3.cx)
        assertEquals(7f, c3.cy)
        assertEquals(9f, c3.r)
        // NodeId travels intact through three rewrites.
        // (NodeId is a value class, so assertEquals — not assertSame:
        // boxing makes identity comparisons unreliable.)
        assertEquals(c0.nodeId, c3.nodeId)
    }
}
