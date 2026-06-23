package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.projection.toCanvas
import com.parsleyj.vektor.core.svg
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Characterization regression: [SvgDocument.renderTree] output is
 * viewBox-space only — no canvas-fit transform is applied at this stage.
 *
 * These tests are expected to **pass today** (the viewBox fit must not change
 * the renderTree contract). They lock in the boundary so a future
 * refactor cannot accidentally fold the fit into renderTree.
 */
class RenderTreeRegressionTest {
    /** Narrow to [Container] without a cast, per the sealed-hierarchy house rule. */
    private fun asContainer(node: Renderable): Container =
        when (node) {
            is Container -> node

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail("expected a Container, got ${node::class.simpleName}")
        }

    /** Narrow to [PathLike] without a cast, per the sealed-hierarchy house rule. */
    private fun asPathLike(node: Renderable): PathLike =
        when (node) {
            is PathLike -> node

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail("expected a PathLike, got ${node::class.simpleName}")
        }

    @Test
    fun `renderTree for a standard circle doc returns viewBox-space tree without fit applied`() {
        // The standard circle document used as a VeKTor demo fixture:
        // viewBox 0 0 200 200, one circle at cx=100 cy=100 r=80.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    circle(cx = 100f, cy = 100f, r = 80f)
                }
            }

        val tree = doc.renderTree()

        // Output: one root Container wrapping one PathLike.
        assertEquals(1, tree.size, "expected one root Container")
        val root = asContainer(tree[0])
        assertEquals(1, root.children.size, "expected one child PathLike")
        val leaf = asPathLike(root.children[0])

        // Root CTM must be identity — no fit applied by renderTree.
        assertEquals(
            Affine.identity(),
            root.ctm,
            "root Container CTM must be identity in viewBox space",
        )

        // Leaf CTM must also be identity (no local transform on the circle).
        assertEquals(
            Affine.identity(),
            leaf.ctm,
            "leaf PathLike CTM must be identity in viewBox space",
        )
    }

    @Test
    fun `renderTree output is stable across two calls on the same document`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    circle(cx = 100f, cy = 100f, r = 80f)
                }
            }

        val tree1 = doc.renderTree()
        val tree2 = doc.renderTree()

        // Both calls must produce structurally identical results.
        assertEquals(1, tree1.size)
        assertEquals(1, tree2.size)
        val root1 = asContainer(tree1[0])
        val root2 = asContainer(tree2[0])
        assertEquals(root1.ctm, root2.ctm, "ctm must be deterministic across calls")
        assertEquals(root1.children.size, root2.children.size)
        assertEquals(
            root1.children[0].ctm,
            root2.children[0].ctm,
            "leaf ctm must be deterministic",
        )
    }

    @Test
    fun `renderTree ignores the viewBox value — coordinate output is unscaled`() {
        // A document with a large viewBox.  renderTree must NOT scale the
        // tree — canvas-space transform is toCanvas's responsibility.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 1000f, 1000f)) {
                    circle(cx = 500f, cy = 500f, r = 100f)
                }
            }
        val tree = doc.renderTree()
        val root = asContainer(tree.single())
        assertEquals(
            Affine.identity(),
            root.ctm,
            "renderTree must not apply viewBox scaling to the root CTM",
        )
    }
}
