package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.IdentityToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.SubtreeMemo
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.document.style.Style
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
import com.parsleyj.vektor.build.document

class ProjectGeometryTest {
    private val redFill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
    private val redResolved = ResolvedPaint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `projects a one-circle SvgSvg into one Container holding one PathLike`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                circle(cx = 50f, cy = 50f, r = 10f, style = Style(fill = redFill))
            }
        val tree = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        assertEquals(expected = 1, actual = tree.size)
        val root = tree[0] as? Container ?: fail(message = "root should be a Container")
        assertEquals(expected = 1, actual = root.children.size)
        val leaf = root.children[0] as? PathLike ?: fail(message = "child should be a PathLike")
        assertEquals(expected = doc.root.children[0].nodeId, actual = leaf.nodeId)
        assertEquals(expected = redResolved, actual = leaf.fill)
    }

    @Test
    fun `PathLike bounds is the circle's local AABB`() {
        val doc =
            svgDoc {
                circle(cx = 50f, cy = 60f, r = 10f)
            }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(expected = Rect(x = 40f, y = 50f, width = 20f, height = 20f), actual = leaf.bounds)
    }

    @Test
    fun `PathLike ctm carries the source node's local transform`() {
        val xform = Affine.translate(tx = 5f, ty = 7f)
        lateinit var c: SvgCircle
        val doc =
            svgDoc {
                c = circle(cx = 0f, cy = 0f, r = 1f, transform = xform)
            }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(expected = xform, actual = leaf.ctm)
        // PathLike.nodeId comes from the source SvgCircle.
        assertEquals(expected = c.nodeId, actual = leaf.nodeId)
    }

    @Test
    fun `circle path is the 4-cubic-Bezier approximation around cx and cy`() {
        val doc =
            svgDoc {
                circle(cx = 10f, cy = 20f, r = 4f)
            }
        val leaf =
            (
                pg(
                    doc = doc,
                    viewport = null,
                    onIssue = NoopIssueSink,
                ).single() as Container
            ).children[0] as PathLike
        val commands = leaf.path.commands
        // MoveTo + 4 CubicTo + Close = 6 commands.
        assertEquals(expected = 6, actual = commands.size)
        // Walk starts at the rightmost point on the circle.
        val first = commands[0] as PathCommand.MoveTo
        assertEquals(expected = 10f + 4f, actual = first.x)
        assertEquals(expected = 20f, actual = first.y)
        // The last cubic ends back at the start (Close follows).
        val lastCubic = commands[4] as PathCommand.CubicTo
        assertEquals(expected = 10f + 4f, actual = lastCubic.x)
        assertEquals(expected = 20f, actual = lastCubic.y)
        assertTrue(actual = commands[5] is PathCommand.Close)
    }

    @Test
    fun `Container bounds unions the children's mapped bounds`() {
        val doc =
            svgDoc {
                circle(cx = 10f, cy = 10f, r = 5f)
                circle(cx = 50f, cy = 50f, r = 5f)
            }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        // Both children have identity ctm and local AABBs:
        //   (5,5)-(15,15) and (45,45)-(55,55)
        // Union: (5,5)-(55,55) → Rect(5, 5, 50, 50).
        assertEquals(expected = Rect(x = 5f, y = 5f, width = 50f, height = 50f), actual = root.bounds)
    }

    @Test
    fun `empty SvgSvg projects to an empty Container with zero bounds`() {
        val doc = Build.document { svg(viewBox = null) {} }
        val root = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single() as Container
        assertEquals(expected = 0, actual = root.children.size)
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 0f, height = 0f), actual = root.bounds)
    }

    @Test
    fun `pipeline binding chain runs identity stages plus projectGeometry`() {
        val doc =
            svgDoc {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        val tree = VektorPipeline.renderTree(document = doc)
        assertEquals(expected = 1, actual = tree.size)
        assertTrue(actual = tree[0] is Container)
    }

    @Test
    fun `no-op stages return reference-equal inputs`() {
        val doc = Build.document { svg(viewBox = null) {} }
        // The real expansion is a no-op on use-free documents and must
        // preserve reference identity (structural-sharing contract).
        assertSame(expected = doc, actual = InliningExpandUses().invoke(doc = doc, onIssue = NoopIssueSink))
        assertSame(expected = doc, actual = IdentityCascadeStyle().invoke(doc = doc, onIssue = NoopIssueSink))
        val tree = listOf<Renderable>()
        assertSame(expected = tree, actual = IdentityToCanvas().invoke(tree = tree, fit = Affine.identity()))
    }

    @Test
    fun `renderTree runs the injected ProjectGeometry once`() {
        val geometry = mock<ProjectGeometry>()
        every { geometry.invoke(doc = any(), viewport = any(), onIssue = any()) } returns emptyList()
        val doc = Build.document { svg(viewBox = null) {} }
        val tree = pipelineWith(geometry = geometry).renderTree(document = doc)
        verify(mode = VerifyMode.exactly(n = 1)) { geometry.invoke(doc = any(), viewport = any(), onIssue = any()) }
        assertEquals(expected = 0, actual = tree.size)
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
        val tree =
            pipelineWith(
                geometry = geometry,
            ).renderTree(
                document = doc,
                viewport = null,
                budget = CreationBudget(),
                issues = NoopIssueSink,
                projectionCache = holder,
            )
        assertEquals(expected = 1, actual = calls.size)
        assertEquals(expected = 0, actual = tree.size)
    }
}

/** The real stages 1, 2 and 4 around an injected stage-3 [geometry]. */
private fun pipelineWith(geometry: ProjectGeometry): VektorPipeline =
    VektorPipeline(
        expandUses = InliningExpandUses(),
        cascadeStyle = InheritingCascadeStyle(),
        projectGeometry = geometry,
        fitToCanvas = RootFitToCanvas(),
    )
