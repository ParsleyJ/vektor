package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.assertAffine
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * Contracts for [RootFitToCanvas] — pipeline stage 4 — and the public
 * [VektorPipeline.toCanvas], which delegates to its injected [ToCanvas].
 *
 * Structural invariants:
 * - [RootFitToCanvas] composes `fit ∘ root.ctm` for each root-level
 *   [Renderable] and returns a new list; children of a root [Container]
 *   are reference-preserved (their own CTMs are unchanged).
 * - When multiple roots are present all of them receive the fit.
 * - An identity fit leaves every CTM unchanged (structurally equal).
 * - [VektorPipeline.toCanvas] delegates to its constructor-injected
 *   [ToCanvas]; a mock there yields the mock's result.
 *
 * Composition order: fit ∘ rootCtm means `fit * rootCtm` (fit maps
 * viewBox space → canvas space, applied after node-local transforms).
 * This matches the KDoc on [RootFitToCanvas]: "post-multiply fit onto
 * root ctms", i.e. newCtm = fit * oldCtm.
 */
class ToCanvasTest {
    // ---- helpers ---------------------------------------------------------------

    @Test
    fun `fit composes onto root ctm leaving children ctms unchanged`() {
        // Root: Container with ctm = translate(10, 20).
        // Child: PathLike with ctm = translate(3, 5).
        // Fit: scale(2, 2).
        // Expected: newRootCtm = fit * oldRootCtm = scale(2,2) * translate(10,20)
        //           = Affine(2,0,0,2,20,40)
        // Child ctm must remain translate(3,5) (reference-equal).
        val rootCtm = Affine.translate(tx = 10f, ty = 20f)
        val childCtm = Affine.translate(tx = 3f, ty = 5f)
        val child = makePathLike(ctm = childCtm)
        val root = makeContainer(ctm = rootCtm, child)
        val fit = Affine.scale(sx = 2f, sy = 2f)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(tree = listOf(element = root), fit = fit)

        assertEquals(expected = 1, actual = result.size, message = "expected one root in result")
        val newRoot = result[0]
        // Affine(2,0,0,2,20,40) — fit * rootCtm
        assertAffine(
            a = 2f,
            b = 0f,
            c = 0f,
            d = 2f,
            e = 20f,
            f = 40f,
            actual = newRoot.ctm,
            label = "root ctm after fit",
        )

        // Child reference and CTM must not have changed.
        when (newRoot) {
            is Container -> {
                assertEquals(expected = 1, actual = newRoot.children.size)
                assertSame(
                    expected = child,
                    actual = newRoot.children[0],
                    message = "child Renderable reference should be preserved unchanged",
                )
                assertAffine(
                    a = 1f,
                    b = 0f,
                    c = 0f,
                    d = 1f,
                    e = 3f,
                    f = 5f,
                    actual = newRoot.children[0].ctm,
                    label = "child ctm after fit (must be unchanged)",
                )
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                fail(message = "root must remain a Container, got ${newRoot::class.simpleName}")
            }
        }
    }

    @Test
    fun `all roots in a multi-root list receive the fit transform`() {
        // Two root PathLikes with different CTMs.
        val ctm1 = Affine.translate(tx = 1f, ty = 0f)
        val ctm2 = Affine.translate(tx = 0f, ty = 2f)
        val root1 = makePathLike(ctm = ctm1)
        val root2 = makePathLike(ctm = ctm2)
        val fit = Affine.scale(sx = 3f, sy = 3f)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(tree = listOf(root1, root2), fit = fit)

        assertEquals(expected = 2, actual = result.size, message = "expected both roots in result")

        // root1: scale(3,3) * translate(1,0) = Affine(3,0,0,3,3,0)
        assertAffine(
            a = 3f,
            b = 0f,
            c = 0f,
            d = 3f,
            e = 3f,
            f = 0f,
            actual = result[0].ctm,
            label = "root1 ctm",
        )
        // root2: scale(3,3) * translate(0,2) = Affine(3,0,0,3,0,6)
        assertAffine(
            a = 3f,
            b = 0f,
            c = 0f,
            d = 3f,
            e = 0f,
            f = 6f,
            actual = result[1].ctm,
            label = "root2 ctm",
        )
    }

    // ---- RootFitToCanvas unit tests --------------------------------------------

    @Test
    fun `document order of roots is preserved after toCanvas`() {
        val ids = (0..2).map { NodeId.mint() }
        val roots =
            ids.map { id ->
                PathLike(
                    nodeId = id,
                    ctm = Affine.identity(),
                    path = PathData(commands = persistentListOf()),
                    fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                    fillRule = FillRule.NonZero,
                    stroke = null,
                    bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f),
                )
            }
        val toCanvas = RootFitToCanvas()
        val result = toCanvas(tree = roots, fit = Affine.scale(sx = 2f, sy = 2f))
        assertEquals(expected = ids, actual = result.map { it.nodeId }, message = "nodeId order must be preserved")
    }

    @Test
    fun `identity fit returns tree with ctms structurally equal to original`() {
        val ctm = Affine.translate(tx = 5f, ty = 7f)
        val root = makePathLike(ctm = ctm)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(tree = listOf(element = root), fit = Affine.identity())

        assertEquals(expected = 1, actual = result.size)
        // identity * ctm == ctm
        assertAffine(
            a = 1f,
            b = 0f,
            c = 0f,
            d = 1f,
            e = 5f,
            f = 7f,
            actual = result[0].ctm,
            label = "identity fit leaves ctm unchanged",
        )
    }

    @Test
    fun `empty tree returns an empty list`() {
        val toCanvas = RootFitToCanvas()
        val result = toCanvas(tree = emptyList(), fit = Affine.scale(sx = 2f, sy = 2f))
        assertEquals(expected = 0, actual = result.size, message = "empty input must produce empty output")
    }

    @Test
    fun `default VektorPipeline toCanvas applies the root fit`() {
        // Default binding is RootFitToCanvas; verify the default
        // instance is wired from the Koin container correctly.
        val ctm = Affine.translate(tx = 10f, ty = 0f)
        val root = makePathLike(ctm = ctm)
        val fit = Affine.scale(sx = 2f, sy = 2f)

        val result = VektorPipeline.toCanvas(tree = listOf<Renderable>(element = root), fit = fit)

        assertEquals(expected = 1, actual = result.size)
        // fit * ctm = scale(2,2) * translate(10,0) = Affine(2,0,0,2,20,0)
        assertAffine(
            a = 2f,
            b = 0f,
            c = 0f,
            d = 2f,
            e = 20f,
            f = 0f,
            actual = result[0].ctm,
            label = "default VektorPipeline.toCanvas",
        )
    }

    @Test
    fun `toCanvas delegates to the injected ToCanvas`() {
        val toCanvas = mock<ToCanvas>()
        every { toCanvas.invoke(tree = any(), fit = any()) } returns emptyList()
        val fit = Affine.scale(sx = 5f, sy = 5f)
        val tree = listOf<Renderable>(element = makePathLike(ctm = Affine.identity()))
        val pipeline =
            VektorPipeline(
                expandUses = InliningExpandUses(),
                cascadeStyle = InheritingCascadeStyle(),
                projectGeometry = mock<ProjectGeometry>(),
                fitToCanvas = toCanvas,
            )

        val result = pipeline.toCanvas(tree = tree, fit = fit)

        assertEquals(
            expected = 0,
            actual = result.size,
            message = "the injected ToCanvas must have produced the result",
        )
        verify { toCanvas.invoke(tree = tree, fit = fit) }
    }

    // ---- VektorPipeline.toCanvas (default instance and injection) ------------------------------

    private fun makePathLike(ctm: Affine): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = PathData(commands = persistentListOf()),
            fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f),
        )

    private fun makeContainer(
        ctm: Affine,
        vararg children: Renderable,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = persistentListOf(*children),
            bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f),
        )
}
