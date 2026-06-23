package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.CoreKoin
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.corePipelineModule
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ExpandUses
import com.parsleyj.vektor.core.projection.IdentityToCanvas
import com.parsleyj.vektor.core.projection.InliningExpandUses
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.ProjectGeometry
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.ToCanvas
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.IdentityCascadeStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.withModuleOverride
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class ProjectGeometryTest {
    private val redFill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
    private val redResolved = ResolvedPaint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `projects a one-circle SvgSvg into one Container holding one PathLike`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    circle(cx = 50f, cy = 50f, r = 10f, style = Style(fill = redFill))
                }
            }
        val tree = pg(doc, { false }, null, NoopIssueSink)
        assertEquals(1, tree.size)
        val root = tree[0] as? Container ?: fail("root should be a Container")
        assertEquals(1, root.children.size)
        val leaf = root.children[0] as? PathLike ?: fail("child should be a PathLike")
        assertEquals(doc.root.children[0].nodeId, leaf.nodeId)
        assertEquals(redResolved, leaf.fill)
    }

    @Test
    fun `PathLike bounds is the circle's local AABB`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 50f, cy = 60f, r = 10f)
                }
            }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(Rect(40f, 50f, 20f, 20f), leaf.bounds)
    }

    @Test
    fun `PathLike ctm carries the source node's local transform`() {
        val xform = Affine.translate(5f, 7f)
        lateinit var c: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    c = circle(cx = 0f, cy = 0f, r = 1f, transform = xform)
                }
            }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(xform, leaf.ctm)
        // PathLike.nodeId comes from the source SvgCircle.
        assertEquals(c.nodeId, leaf.nodeId)
    }

    @Test
    fun `circle path is the 4-cubic-Bezier approximation around cx and cy`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 10f, cy = 20f, r = 4f)
                }
            }
        val leaf = (pg(doc, { false }, null, NoopIssueSink).single() as Container).children[0] as PathLike
        val commands = leaf.path.commands
        // MoveTo + 4 CubicTo + Close = 6 commands.
        assertEquals(6, commands.size)
        // Walk starts at the rightmost point on the circle.
        val first = commands[0] as PathCommand.MoveTo
        assertEquals(10f + 4f, first.x)
        assertEquals(20f, first.y)
        // The last cubic ends back at the start (Close follows).
        val lastCubic = commands[4] as PathCommand.CubicTo
        assertEquals(10f + 4f, lastCubic.x)
        assertEquals(20f, lastCubic.y)
        assertTrue(commands[5] is PathCommand.Close)
    }

    @Test
    fun `Container bounds unions the children's mapped bounds`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 10f, cy = 10f, r = 5f)
                    circle(cx = 50f, cy = 50f, r = 5f)
                }
            }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        // Both children have identity ctm and local AABBs:
        //   (5,5)-(15,15) and (45,45)-(55,55)
        // Union: (5,5)-(55,55) → Rect(5, 5, 50, 50).
        assertEquals(Rect(5f, 5f, 50f, 50f), root.bounds)
    }

    @Test
    fun `empty SvgSvg projects to an empty Container with zero bounds`() {
        val doc = Build.document { svg(viewBox = null) {} }
        val root = pg(doc, { false }, null, NoopIssueSink).single() as Container
        assertEquals(0, root.children.size)
        assertEquals(Rect(0f, 0f, 0f, 0f), root.bounds)
    }

    @Test
    fun `pipeline binding chain runs identity stages plus projectGeometry`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f)
                }
            }
        val tree = doc.renderTree()
        assertEquals(1, tree.size)
        assertTrue(tree[0] is Container)
    }

    @Test
    fun `no-op stages return reference-equal inputs`() {
        val doc = Build.document { svg(viewBox = null) {} }
        // The real expansion is a no-op on use-free documents and must
        // preserve reference identity (structural-sharing contract).
        assertSame(doc, InliningExpandUses().invoke(doc, NoopIssueSink))
        assertSame(doc, IdentityCascadeStyle().invoke(doc, NoopIssueSink))
        val tree = listOf<Renderable>()
        assertSame(tree, IdentityToCanvas().invoke(tree, Affine.identity()))
    }

    @Test
    fun `renderTree honors a custom binding for stage isolation`() {
        // Recording stub for ProjectGeometry: capture how many times
        // it gets called with what.
        var calls = 0
        val recording =
            ProjectGeometry { _, _, _, _ ->
                calls++
                emptyList()
            }
        withModuleOverride(CoreKoin.koin, corePipelineModule, module { single<ProjectGeometry> { recording } }) {
            val doc = Build.document { svg(viewBox = null) {} }
            val tree = doc.renderTree()
            assertEquals(1, calls)
            assertEquals(0, tree.size)
        }
    }

    @Test
    fun `renderTree forwards isSlot to projectGeometry`() {
        var seenIsSlot: ((SvgNode) -> Boolean)? = null
        val recording =
            ProjectGeometry { _, isSlot, _, _ ->
                seenIsSlot = isSlot
                emptyList()
            }
        withModuleOverride(CoreKoin.koin, corePipelineModule, module { single<ProjectGeometry> { recording } }) {
            val doc = Build.document { svg(viewBox = null) {} }
            val predicate: (SvgNode) -> Boolean = { true }
            doc.renderTree(isSlot = predicate)
            assertSame(predicate, seenIsSlot)
        }
    }

    @Test
    fun `isSlot match on a shape emits a SlotMarker carrying node-local ctm and bounds`() {
        val xform = Affine.translate(5f, 7f)
        lateinit var c: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    c = circle(cx = 50f, cy = 60f, r = 10f, transform = xform)
                }
            }
        val root = pg(doc, { it === c }, null, NoopIssueSink).single() as Container
        val marker = root.children.single() as? SlotMarker ?: fail("child should be a SlotMarker")
        assertEquals(c.nodeId, marker.nodeId)
        assertEquals(SlotUnderlyingKind.Geometry, marker.underlyingKind)
        // ctm is node-local (the fit/ancestor transforms are applied later);
        // bounds is the geometry AABB, independent of the ctm.
        assertEquals(xform, marker.ctm)
        assertEquals(Rect(40f, 50f, 20f, 20f), marker.bounds)
        // The marker carries the post-expansion source node directly.
        assertSame(c, marker.node)
        // The underlying PathLike is NOT emitted for the matched node.
        assertTrue(root.children.none { it is PathLike }, "the slotted shape's PathLike must be dropped")
    }

    @Test
    fun `isSlot match on text emits a SlotMarker tagged Text with the generous estimate`() {
        lateinit var t: SvgText
        val doc =
            Build.document {
                svg(viewBox = null) {
                    t = text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"Hi" }
                }
            }
        val root = pg(doc, { it === t }, null, NoopIssueSink).single() as Container
        val marker = root.children.single() as? SlotMarker ?: fail("child should be a SlotMarker")
        assertEquals(t.nodeId, marker.nodeId)
        assertEquals(SlotUnderlyingKind.Text, marker.underlyingKind)
        // Reuses the core text-bounds estimate: width = chars·fontSize,
        // box = (anchor.x − w, anchor.y − 2·font, 2w, 4·font).
        assertEquals(Rect(-38f, -8f, 96f, 96f), marker.bounds)
        assertTrue(root.children.none { it is TextLike }, "the slotted text's TextLike must be dropped")
    }

    @Test
    fun `isSlot match on a container emits one SlotMarker and drops the whole subtree`() {
        lateinit var grp: SvgG
        val doc =
            Build.document {
                svg(viewBox = null) {
                    grp =
                        g {
                            circle(cx = 0f, cy = 0f, r = 5f)
                            circle(cx = 20f, cy = 20f, r = 5f)
                        }
                }
            }
        val root = pg(doc, { it === grp }, null, NoopIssueSink).single() as Container
        val marker = root.children.single() as? SlotMarker ?: fail("child should be a SlotMarker")
        assertEquals(grp.nodeId, marker.nodeId)
        assertEquals(SlotUnderlyingKind.Geometry, marker.underlyingKind)
        // bounds is the union of the (excluded) children's mapped AABBs.
        assertEquals(Rect(-5f, -5f, 30f, 30f), marker.bounds)
        // A SlotMarker has no children field; the subtree is gone by construction.
        assertSame(grp, marker.node)
    }

    @Test
    fun `non-matched siblings project normally alongside a slot`() {
        lateinit var slotted: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    slotted = circle(cx = 10f, cy = 10f, r = 5f)
                    circle(cx = 50f, cy = 50f, r = 5f)
                }
            }
        val root = pg(doc, { it === slotted }, null, NoopIssueSink).single() as Container
        assertEquals(2, root.children.size)
        assertTrue(root.children[0] is SlotMarker, "matched sibling is a SlotMarker")
        assertTrue(root.children[1] is PathLike, "unmatched sibling still projects to a PathLike")
    }
}
