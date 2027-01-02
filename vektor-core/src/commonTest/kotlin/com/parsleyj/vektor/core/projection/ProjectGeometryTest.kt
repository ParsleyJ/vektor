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
import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.ProjectionCache
import com.parsleyj.vektor.core.VektorPipeline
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
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.IdentityToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.SubtreeMemo
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.IdentityCascadeStyle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.svgDoc
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import dev.mokkery.verify.VerifyMode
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
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 50f, cy = 50f, r = 10f, style = Style(fill = redFill))
            }
        val tree = pg(doc, null, NoopIssueSink)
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
            svgDoc {
                circle(cx = 50f, cy = 60f, r = 10f)
            }
        val root = pg(doc, null, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(Rect(40f, 50f, 20f, 20f), leaf.bounds)
    }

    @Test
    fun `PathLike ctm carries the source node's local transform`() {
        val xform = Affine.translate(5f, 7f)
        lateinit var c: SvgCircle
        val doc =
            svgDoc {
                c = circle(cx = 0f, cy = 0f, r = 1f, transform = xform)
            }
        val root = pg(doc, null, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(xform, leaf.ctm)
        // PathLike.nodeId comes from the source SvgCircle.
        assertEquals(c.nodeId, leaf.nodeId)
    }

    @Test
    fun `circle path is the 4-cubic-Bezier approximation around cx and cy`() {
        val doc =
            svgDoc {
                circle(cx = 10f, cy = 20f, r = 4f)
            }
        val leaf = (pg(doc, null, NoopIssueSink).single() as Container).children[0] as PathLike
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
            svgDoc {
                circle(cx = 10f, cy = 10f, r = 5f)
                circle(cx = 50f, cy = 50f, r = 5f)
            }
        val root = pg(doc, null, NoopIssueSink).single() as Container
        // Both children have identity ctm and local AABBs:
        //   (5,5)-(15,15) and (45,45)-(55,55)
        // Union: (5,5)-(55,55) → Rect(5, 5, 50, 50).
        assertEquals(Rect(5f, 5f, 50f, 50f), root.bounds)
    }

    @Test
    fun `empty SvgSvg projects to an empty Container with zero bounds`() {
        val doc = Build.document { svg(viewBox = null) {} }
        val root = pg(doc, null, NoopIssueSink).single() as Container
        assertEquals(0, root.children.size)
        assertEquals(Rect(0f, 0f, 0f, 0f), root.bounds)
    }

    @Test
    fun `pipeline binding chain runs identity stages plus projectGeometry`() {
        val doc =
            svgDoc {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        val tree = VektorPipeline.renderTree(doc)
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
    fun `renderTree runs the injected ProjectGeometry once`() {
        val geometry = mock<ProjectGeometry>()
        every { geometry.invoke(any(), any(), any()) } returns emptyList()
        val doc = Build.document { svg(viewBox = null) {} }
        val tree = pipelineWith(geometry).renderTree(doc)
        verify(VerifyMode.exactly(1)) { geometry.invoke(any(), any(), any()) }
        assertEquals(0, tree.size)
    }

    @Test
    fun `renderTree with a projection cache keeps the injected ProjectGeometry`() {
        val calls = mutableListOf<Unit>()
        val geometry =
            ProjectGeometry { _, _, _ ->
                calls += Unit
                emptyList()
            }
        val holder =
            object : ProjectionCache {
                override fun subtreeMemo(): Any = SubtreeMemo(maxEntries = 0)
            }
        val doc = Build.document { svg(viewBox = null) {} }
        val tree = pipelineWith(geometry).renderTree(doc, null, CreationBudget(), NoopIssueSink, holder)
        assertEquals(1, calls.size)
        assertEquals(0, tree.size)
    }
}

/** The real stages 1, 2 and 4 around an injected stage-3 [geometry]. */
private fun pipelineWith(geometry: ProjectGeometry): VektorPipeline =
    VektorPipeline(InliningExpandUses(), InheritingCascadeStyle(), geometry, RootFitToCanvas())
