package com.parsleyj.vektor.core

import org.koin.core.module.Module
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
        val doc = Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 50f, cy = 50f, r = 10f, style = Style(fill = redFill))
            }
        }
        val tree = pg(doc, { false }, NoopIssueSink)
        assertEquals(1, tree.size)
        val root = tree[0] as? Container ?: fail("root should be a Container")
        assertEquals(1, root.children.size)
        val leaf = root.children[0] as? PathLike ?: fail("child should be a PathLike")
        assertEquals(doc.root.children[0].nodeId, leaf.nodeId)
        assertEquals(redResolved, leaf.fill)
    }

    @Test
    fun `PathLike bounds is the circle's local AABB`() {
        val doc = Build.document {
            svg(viewBox = null) {
                circle(cx = 50f, cy = 60f, r = 10f)
            }
        }
        val root = pg(doc, { false }, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(Rect(40f, 50f, 20f, 20f), leaf.bounds)
    }

    @Test
    fun `PathLike ctm carries the source node's local transform`() {
        val xform = Affine.translate(5f, 7f)
        lateinit var c: SvgCircle
        val doc = Build.document {
            svg(viewBox = null) {
                c = circle(cx = 0f, cy = 0f, r = 1f, transform = xform)
            }
        }
        val root = pg(doc, { false }, NoopIssueSink).single() as Container
        val leaf = root.children[0] as PathLike
        assertEquals(xform, leaf.ctm)
        // PathLike.nodeId comes from the source SvgCircle.
        assertEquals(c.nodeId, leaf.nodeId)
    }

    @Test
    fun `circle path is the 4-cubic-Bezier approximation around cx and cy`() {
        val doc = Build.document {
            svg(viewBox = null) {
                circle(cx = 10f, cy = 20f, r = 4f)
            }
        }
        val leaf = (pg(doc, { false }, NoopIssueSink).single() as Container).children[0] as PathLike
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
        val doc = Build.document {
            svg(viewBox = null) {
                circle(cx = 10f, cy = 10f, r = 5f)
                circle(cx = 50f, cy = 50f, r = 5f)
            }
        }
        val root = pg(doc, { false }, NoopIssueSink).single() as Container
        // Both children have identity ctm and local AABBs:
        //   (5,5)-(15,15) and (45,45)-(55,55)
        // Union: (5,5)-(55,55) → Rect(5, 5, 50, 50).
        assertEquals(Rect(5f, 5f, 50f, 50f), root.bounds)
    }

    @Test
    fun `empty SvgSvg projects to an empty Container with zero bounds`() {
        val doc = Build.document { svg(viewBox = null) {} }
        val root = pg(doc, { false }, NoopIssueSink).single() as Container
        assertEquals(0, root.children.size)
        assertEquals(Rect(0f, 0f, 0f, 0f), root.bounds)
    }

    @Test
    fun `pipeline binding chain runs identity stages plus projectGeometry`() {
        val doc = Build.document {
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
        assertSame(doc, IdentityCascadeStyle().invoke(doc))
        val tree = listOf<Renderable>()
        assertSame(tree, IdentityToCanvas().invoke(tree, Affine.identity()))
    }

    @Test
    fun `renderTree honors a custom binding for stage isolation`() {
        // Recording stub for ProjectGeometry: capture how many times
        // it gets called with what.
        var calls = 0
        val recording = ProjectGeometry { _, _, _ ->
            calls++
            emptyList()
        }
        withPipelineOverride(module { single<ProjectGeometry> { recording } }) {
            val doc = Build.document { svg(viewBox = null) {} }
            val tree = doc.renderTree()
            assertEquals(1, calls)
            assertEquals(0, tree.size)
        }
    }

    @Test
    fun `renderTree forwards isSlot to projectGeometry`() {
        var seenIsSlot: ((SvgNode) -> Boolean)? = null
        val recording = ProjectGeometry { _, isSlot, _ ->
            seenIsSlot = isSlot
            emptyList()
        }
        withPipelineOverride(module { single<ProjectGeometry> { recording } }) {
            val doc = Build.document { svg(viewBox = null) {} }
            val predicate: (SvgNode) -> Boolean = { true }
            doc.renderTree(isSlot = predicate)
            assertSame(predicate, seenIsSlot)
        }
    }

    /**
     * Load [override] into the isolated core container for the
     * duration of [block], then restore the default bindings.
     *
     * Per Koin's isolated-context testing guidance the override is
     * loaded with module-override semantics; unloading it afterwards
     * drops the shared definition keys entirely, so the base
     * [corePipelineModule] must be re-loaded — unload alone would
     * leave the container empty for subsequent tests.
     */
    private fun withPipelineOverride(override: Module, block: () -> Unit) {
        CoreKoin.koin.loadModules(listOf(override))
        try {
            block()
        } finally {
            CoreKoin.koin.unloadModules(listOf(override))
            CoreKoin.koin.loadModules(listOf(corePipelineModule))
        }
    }
}
