package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document

class SvgNodeTest {
    @Test
    fun `SvgCircle stores its fields`() {
        val fill = Paint.Solid(color = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f))
        val c = makeCircle(cx = 10f, cy = 20f, r = 5f, fill = fill)
        assertEquals(expected = 10f, actual = c.cx)
        assertEquals(expected = 20f, actual = c.cy)
        assertEquals(expected = 5f, actual = c.r)
        assertEquals<Paint?>(expected = fill, actual = c.style.fill)
    }

    @Test
    fun `SvgCircle transform defaults to identity`() {
        val c = makeCircle()
        assertEquals(expected = Affine.identity(), actual = c.transform)
    }

    @Test
    fun `SvgCircle is an SvgNode but not an SvgContainer`() {
        val c: SvgNode = makeCircle()
        assertTrue(actual = c !is SvgContainer)
    }

    @Test
    fun `SvgSvg is an SvgContainer`() {
        val svg: SvgNode =
            SvgSvg(
                nodeId = NodeId.mint(),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                children = persistentListOf(),
            )
        assertTrue(actual = svg is SvgContainer)
        assertTrue(actual = svg is SvgSvg)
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
        assertEquals(expected = 2, actual = svg.children.size)
        assertEquals(expected = a, actual = svg.children[0])
        assertEquals(expected = b, actual = svg.children[1])
    }

    @Test
    fun `SvgCircle Cx attribute reads and copy-writes preserving NodeId`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        assertEquals(expected = 1f, actual = SvgCircle.Cx.get(node = c))

        // .set returns a new instance...
        val updated = SvgCircle.Cx.set(node = c, value = 42f)
        assertNotSame(illegal = c, actual = updated)
        assertEquals(expected = 42f, actual = updated.cx)

        // ...with every other field preserved...
        assertEquals(expected = c.cy, actual = updated.cy)
        assertEquals(expected = c.r, actual = updated.r)
        assertEquals(expected = c.style, actual = updated.style)
        assertEquals(expected = c.transform, actual = updated.transform)

        // ...and the same NodeId.
        assertEquals(expected = c.nodeId, actual = updated.nodeId)
    }

    @Test
    fun `SvgCircle every attribute round-trips through get and set`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        val xform2 = Affine.translate(tx = 10f, ty = 20f)

        assertEquals(expected = 99f, actual = SvgCircle.Cx.set(node = c, value = 99f).cx)
        assertEquals(expected = 99f, actual = SvgCircle.Cy.set(node = c, value = 99f).cy)
        assertEquals(expected = 99f, actual = SvgCircle.R.set(node = c, value = 99f).r)
        assertEquals(expected = xform2, actual = Attributes.Transform.set(node = c, value = xform2).transform)
    }

    @Test
    fun `SvgSvg ViewBox attribute round-trips`() {
        val svg = SvgSvg(nodeId = NodeId.mint(), viewBox = null, children = persistentListOf())
        val box = Rect(x = 0f, y = 0f, width = 200f, height = 200f)
        val updated = SvgSvg.ViewBox.set(node = svg, value = box)
        assertEquals(expected = box, actual = updated.viewBox)
        assertEquals(expected = svg.nodeId, actual = updated.nodeId)
    }

    @Test
    fun `NodeId mint produces unique values`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertNotSame(illegal = a, actual = b)
        assertTrue(actual = a != b)
    }

    @Test
    fun `SvgCircle copy preserves attribute behavior across multiple set chains`() {
        val c0 = makeCircle(cx = 0f, cy = 0f, r = 1f)
        val c1 = SvgCircle.Cx.set(node = c0, value = 5f)
        val c2 = SvgCircle.Cy.set(node = c1, value = 7f)
        val c3 = SvgCircle.R.set(node = c2, value = 9f)
        assertEquals(expected = 5f, actual = c3.cx)
        assertEquals(expected = 7f, actual = c3.cy)
        assertEquals(expected = 9f, actual = c3.r)
        // NodeId travels intact through three rewrites.
        // (NodeId is a value class, so assertEquals — not assertSame:
        // boxing makes identity comparisons unreliable.)
        assertEquals(expected = c0.nodeId, actual = c3.nodeId)
    }

    @Test
    fun `Attributes Style lens reads and copy-writes preserving NodeId`() {
        val s1 = Style(fill = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)))
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f).copy(style = s1)
        assertEquals(expected = s1, actual = Attributes.Style.get(node = c))

        val s2 = Style(fill = Paint.None, opacity = 0.5f)
        val updated = Attributes.Style.set(node = c, value = s2)
        assertNotSame(illegal = c, actual = updated)
        assertEquals(expected = s2, actual = updated.style)
        // The cross-cutting set must not disturb identity.
        assertEquals(expected = c.nodeId, actual = updated.nodeId)
    }

    // --- Shared `Attributes.Style` / `Attributes.Transform` lenses ---
    // These specify the cross-cutting lenses that replace the 30 per-companion
    // Style/Transform declarations. Their set side routes through the
    // `withStyle`/`withTransform` rewriters.

    @Test
    fun `Attributes Style lens preserves the concrete subtype across set`() {
        val s2 = Style(fill = Paint.None, opacity = 0.5f)

        // Shape arm: a graphics leaf must come back as its concrete type,
        // not widened to SvgStylable at runtime.
        val circle = makeCircle()
        val updatedCircle = Attributes.Style.set(node = circle, value = s2)
        val narrowedCircle = assertIs<SvgCircle>(value = updatedCircle)
        assertEquals(expected = s2, actual = narrowedCircle.style)

        // Container arm: same guarantee for a container subtype.
        val g = Build.g(children = persistentListOf())
        val updatedG = Attributes.Style.set(node = g, value = s2)
        val narrowedG = assertIs<SvgG>(value = updatedG)
        assertEquals(expected = s2, actual = narrowedG.style)
    }

    @Test
    fun `Attributes Transform lens round-trips on a shape`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        val xform2 = Affine.translate(tx = 10f, ty = 20f)
        val updated = Attributes.Transform.set(node = c, value = xform2)
        assertEquals(expected = xform2, actual = updated.transform)
        assertEquals(expected = c.nodeId, actual = updated.nodeId)
    }

    @Test
    fun `Attributes Transform lens round-trips on a non-stylable node`() {
        // <title> is an SvgNode but NOT SvgStylable — only `withTransform`
        // (over all SvgNode subtypes) can reach it. Pins that arm.
        val title = Build.title(text = "hello")
        val xform = Affine.translate(tx = 3f, ty = 4f)
        val updated = Attributes.Transform.set(node = title, value = xform)
        assertEquals(expected = xform, actual = updated.transform)
        val narrowed = assertIs<SvgTitle>(value = updated)
        assertEquals(expected = "hello", actual = narrowed.text)
        assertEquals(expected = title.nodeId, actual = narrowed.nodeId)
    }

    @Test
    fun `Attributes Style and Transform set each leave the other field untouched`() {
        val c =
            makeCircle()
                .copy(
                    style = Style(fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))),
                    transform = Affine.translate(tx = 5f, ty = 6f),
                )

        // Setting style must not rewire the transform arm.
        val s2 = Style(fill = Paint.None, opacity = 0.25f)
        assertEquals(expected = c.transform, actual = Attributes.Style.set(node = c, value = s2).transform)

        // Setting transform must not rewire the style arm.
        // `Attributes.Transform.set` returns `SvgNode` (no `style`), so narrow
        // back to the concrete stylable subtype to read it.
        val t2 = Affine.rotate(radians = 1f)
        val afterTransform = assertIs<SvgCircle>(value = Attributes.Transform.set(node = c, value = t2))
        assertEquals(expected = c.style, actual = afterTransform.style)
    }

    @Test
    fun `doc set via Attributes Transform updates the g and preserves every NodeId`() {
        var gId: NodeId? = null
        var circleId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    val group =
                        g {
                            circleId = circle(cx = 0f, cy = 0f, r = 1f).nodeId
                        }
                    gId = group.nodeId
                }
            }
        val groupId = gId ?: fail(message = "g id not captured")
        val innerCircleId = circleId ?: fail(message = "circle id not captured")

        val t = Affine.rotate(radians = 1f)
        val updated = doc.set(id = groupId, attr = Attributes.Transform, value = t)

        val g = assertIs<SvgG>(value = updated.root.children.single())
        assertEquals(expected = t, actual = g.transform)
        // The whole subtree's identities survive the structurally shared rebuild.
        assertEquals(expected = groupId, actual = g.nodeId)
        val innerCircle = assertIs<SvgCircle>(value = g.children.single())
        assertEquals(expected = innerCircleId, actual = innerCircle.nodeId)
    }

    private fun makeCircle(
        cx: Float = 0f,
        cy: Float = 0f,
        r: Float = 1f,
        fill: Paint? = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
        transform: Affine = Affine.identity(),
    ): SvgCircle =
        SvgCircle(nodeId = NodeId.mint(), cx = cx, cy = cy, r = r, style = Style(fill = fill), transform = transform)
}
