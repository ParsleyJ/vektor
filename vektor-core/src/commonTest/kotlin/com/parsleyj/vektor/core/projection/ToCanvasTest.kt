package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.CoreKoin
import com.parsleyj.vektor.core.coreToCanvasModule
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.RootFitToCanvas
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.ToCanvas
import com.parsleyj.vektor.core.projection.toCanvas
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.testutil.assertAffine
import com.parsleyj.vektor.testsupport.withModuleOverride
import kotlinx.collections.immutable.persistentListOf
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * Contracts for [RootFitToCanvas] — pipeline stage 4 — and the public
 * [List.toCanvas] extension that resolves it through [CoreKoin].
 *
 * Structural invariants:
 * - [RootFitToCanvas] composes `fit ∘ root.ctm` for each root-level
 *   [Renderable] and returns a new list; children of a root [Container]
 *   are reference-preserved (their own CTMs are unchanged).
 * - When multiple roots are present all of them receive the fit.
 * - An identity fit leaves every CTM unchanged (structurally equal).
 * - The public [List.toCanvas] extension resolves [ToCanvas] through
 *   [CoreKoin] — overriding the binding yields the override's behavior.
 *
 * Composition order: fit ∘ rootCtm means `fit * rootCtm` (fit maps
 * viewBox space → canvas space, applied after node-local transforms).
 * This matches the KDoc on [RootFitToCanvas]: "post-multiply fit onto
 * root ctms", i.e. newCtm = fit * oldCtm.
 */
class ToCanvasTest {
    // ---- helpers ---------------------------------------------------------------

    private fun makePathLike(ctm: Affine): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = ctm,
            path = PathData(persistentListOf()),
            fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = Rect(0f, 0f, 1f, 1f),
        )

    private fun makeContainer(
        ctm: Affine,
        vararg children: Renderable,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = persistentListOf(*children),
            bounds = Rect(0f, 0f, 1f, 1f),
        )

    // ---- RootFitToCanvas unit tests --------------------------------------------

    @Test
    fun `fit composes onto root ctm leaving children ctms unchanged`() {
        // Root: Container with ctm = translate(10, 20).
        // Child: PathLike with ctm = translate(3, 5).
        // Fit: scale(2, 2).
        // Expected: newRootCtm = fit * oldRootCtm = scale(2,2) * translate(10,20)
        //           = Affine(2,0,0,2,20,40)
        // Child ctm must remain translate(3,5) (reference-equal).
        val rootCtm = Affine.translate(10f, 20f)
        val childCtm = Affine.translate(3f, 5f)
        val child = makePathLike(childCtm)
        val root = makeContainer(rootCtm, child)
        val fit = Affine.scale(2f, 2f)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(listOf(root), fit)

        assertEquals(1, result.size, "expected one root in result")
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
                assertEquals(1, newRoot.children.size)
                assertSame(
                    child,
                    newRoot.children[0],
                    "child Renderable reference should be preserved unchanged",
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
                fail("root must remain a Container, got ${newRoot::class.simpleName}")
            }
        }
    }

    @Test
    fun `all roots in a multi-root list receive the fit transform`() {
        // Two root PathLikes with different CTMs.
        val ctm1 = Affine.translate(1f, 0f)
        val ctm2 = Affine.translate(0f, 2f)
        val root1 = makePathLike(ctm1)
        val root2 = makePathLike(ctm2)
        val fit = Affine.scale(3f, 3f)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(listOf(root1, root2), fit)

        assertEquals(2, result.size, "expected both roots in result")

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

    @Test
    fun `document order of roots is preserved after toCanvas`() {
        val ids = (0..2).map { NodeId.mint() }
        val roots =
            ids.map { id ->
                PathLike(
                    nodeId = id,
                    ctm = Affine.identity(),
                    path = PathData(persistentListOf()),
                    fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
                    fillRule = FillRule.NonZero,
                    stroke = null,
                    bounds = Rect(0f, 0f, 1f, 1f),
                )
            }
        val toCanvas = RootFitToCanvas()
        val result = toCanvas(roots, Affine.scale(2f, 2f))
        assertEquals(ids, result.map { it.nodeId }, "nodeId order must be preserved")
    }

    @Test
    fun `identity fit returns tree with ctms structurally equal to original`() {
        val ctm = Affine.translate(5f, 7f)
        val root = makePathLike(ctm)

        val toCanvas = RootFitToCanvas()
        val result = toCanvas(listOf(root), Affine.identity())

        assertEquals(1, result.size)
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
        val result = toCanvas(emptyList(), Affine.scale(2f, 2f))
        assertEquals(0, result.size, "empty input must produce empty output")
    }

    // ---- List.toCanvas integration (Koin binding) ------------------------------

    @Test
    fun `List-toCanvas resolves ToCanvas from CoreKoin and applies the fit`() {
        // Default binding is RootFitToCanvas; verify the extension
        // plumbs through the Koin container correctly.
        val ctm = Affine.translate(10f, 0f)
        val root = makePathLike(ctm)
        val fit = Affine.scale(2f, 2f)

        val result = listOf<Renderable>(root).toCanvas(fit)

        assertEquals(1, result.size)
        // fit * ctm = scale(2,2) * translate(10,0) = Affine(2,0,0,2,20,0)
        assertAffine(
            a = 2f,
            b = 0f,
            c = 0f,
            d = 2f,
            e = 20f,
            f = 0f,
            actual = result[0].ctm,
            label = "toCanvas extension via Koin",
        )
    }

    @Test
    fun `List-toCanvas delegates to an overridden ToCanvas binding`() {
        // Substitute a recording stub that always returns an empty list.
        var capturedFit: Affine? = null
        val stub =
            ToCanvas { _, fit ->
                capturedFit = fit
                emptyList()
            }
        val fit = Affine.scale(5f, 5f)
        val root = makePathLike(Affine.identity())

        // Restore via coreToCanvasModule: ToCanvas is bound there, not in
        // corePipelineModule (issue #59 split it out of the projection stages).
        withModuleOverride(CoreKoin.koin, coreToCanvasModule, module { single<ToCanvas> { stub } }) {
            val result = listOf<Renderable>(root).toCanvas(fit)
            assertEquals(0, result.size, "stub must have been called")
            assertNotNull(capturedFit, "fit must be forwarded to the stub")
            assertAffine(
                a = 5f,
                b = 0f,
                c = 0f,
                d = 5f,
                e = 0f,
                f = 0f,
                actual = capturedFit,
                label = "captured fit",
            )
        }
    }
}
