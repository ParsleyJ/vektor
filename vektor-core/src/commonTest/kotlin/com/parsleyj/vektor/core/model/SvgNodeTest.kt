package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.model.get
import com.parsleyj.vektor.core.model.replace
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.model.withStyle
import com.parsleyj.vektor.core.model.withTransform
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.core.text
import com.parsleyj.vektor.core.title
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.test.fail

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
        val xform2 = Affine.translate(10f, 20f)

        assertEquals(99f, SvgCircle.Cx.set(c, 99f).cx)
        assertEquals(99f, SvgCircle.Cy.set(c, 99f).cy)
        assertEquals(99f, SvgCircle.R.set(c, 99f).r)
        assertEquals(xform2, Attributes.Transform.set(c, xform2).transform)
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

    // --- Issue #20: shared `Attributes.Style` / `Attributes.Transform` lenses ---
    // These specify the cross-cutting lenses that replace the 30 per-companion
    // Style/Transform declarations. Their set side routes through the
    // `withStyle`/`withTransform` rewriters (currently TODO stubs), so every
    // `.set(...)` here throws NotImplementedError until the GREEN phase lands —
    // the expected RED-phase failure. Reads (`.get`) work today.

    @Test
    fun `Attributes Style lens reads and copy-writes preserving NodeId`() {
        val s1 = Style(fill = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f)))
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f).copy(style = s1)
        assertEquals(s1, Attributes.Style.get(c))

        val s2 = Style(fill = Paint.None, opacity = 0.5f)
        val updated = Attributes.Style.set(c, s2)
        assertNotSame(c, updated)
        assertEquals(s2, updated.style)
        // The cross-cutting set must not disturb identity.
        assertEquals(c.nodeId, updated.nodeId)
    }

    @Test
    fun `Attributes Style lens preserves the concrete subtype across set`() {
        val s2 = Style(fill = Paint.None, opacity = 0.5f)

        // Shape arm: a graphics leaf must come back as its concrete type,
        // not widened to SvgStylable at runtime.
        val circle = makeCircle()
        val updatedCircle = Attributes.Style.set(circle, s2)
        val narrowedCircle = assertIs<SvgCircle>(updatedCircle)
        assertEquals(s2, narrowedCircle.style)

        // Container arm: same guarantee for a container subtype.
        val g = Build.g(children = persistentListOf())
        val updatedG = Attributes.Style.set(g, s2)
        val narrowedG = assertIs<SvgG>(updatedG)
        assertEquals(s2, narrowedG.style)
    }

    @Test
    fun `Attributes Transform lens round-trips on a shape`() {
        val c = makeCircle(cx = 1f, cy = 2f, r = 3f)
        val xform2 = Affine.translate(10f, 20f)
        val updated = Attributes.Transform.set(c, xform2)
        assertEquals(xform2, updated.transform)
        assertEquals(c.nodeId, updated.nodeId)
    }

    @Test
    fun `Attributes Transform lens round-trips on a non-stylable node`() {
        // <title> is an SvgNode but NOT SvgStylable — only `withTransform`
        // (over all SvgNode subtypes) can reach it. Pins that arm.
        val title = Build.title(text = "hello")
        val xform = Affine.translate(3f, 4f)
        val updated = Attributes.Transform.set(title, xform)
        assertEquals(xform, updated.transform)
        val narrowed = assertIs<SvgTitle>(updated)
        assertEquals("hello", narrowed.text)
        assertEquals(title.nodeId, narrowed.nodeId)
    }

    @Test
    fun `Attributes Style and Transform set each leave the other field untouched`() {
        val c =
            makeCircle()
                .copy(
                    style = Style(fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))),
                    transform = Affine.translate(5f, 6f),
                )

        // Setting style must not rewire the transform arm.
        val s2 = Style(fill = Paint.None, opacity = 0.25f)
        assertEquals(c.transform, Attributes.Style.set(c, s2).transform)

        // Setting transform must not rewire the style arm.
        // `Attributes.Transform.set` returns `SvgNode` (no `style`), so narrow
        // back to the concrete stylable subtype to read it.
        val t2 = Affine.rotate(1f)
        val afterTransform = assertIs<SvgCircle>(Attributes.Transform.set(c, t2))
        assertEquals(c.style, afterTransform.style)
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
        val groupId = gId ?: fail("g id not captured")
        val innerCircleId = circleId ?: fail("circle id not captured")

        val t = Affine.rotate(1f)
        val updated = doc.set(groupId, Attributes.Transform, t)

        val g = assertIs<SvgG>(updated.root.children.single())
        assertEquals(t, g.transform)
        // The whole subtree's identities survive the structurally shared rebuild.
        assertEquals(groupId, g.nodeId)
        val innerCircle = assertIs<SvgCircle>(g.children.single())
        assertEquals(innerCircleId, innerCircle.nodeId)
    }
}
