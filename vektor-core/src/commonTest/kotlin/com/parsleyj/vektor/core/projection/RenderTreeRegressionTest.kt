package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asPathLike
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Characterization regression: [VektorPipeline.renderTree] output is
 * viewBox-space only — no canvas-fit transform is applied at this stage.
 *
 * These tests are expected to **pass today** (the viewBox fit must not change
 * the renderTree contract). They lock in the boundary so a future
 * refactor cannot accidentally fold the fit into renderTree.
 */
class RenderTreeRegressionTest {
    @Test
    fun `renderTree for a standard circle doc returns viewBox-space tree without fit applied`() {
        // The standard circle document used as a VeKTor demo fixture:
        // viewBox 0 0 200 200, one circle at cx=100 cy=100 r=80.
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f)) {
                circle(cx = 100f, cy = 100f, r = 80f)
            }

        val tree = VektorPipeline.renderTree(document = doc)

        // Output: one root Container wrapping one PathLike.
        assertEquals(expected = 1, actual = tree.size, message = "expected one root Container")
        val root = asContainer(node = tree[0])
        assertEquals(expected = 1, actual = root.children.size, message = "expected one child PathLike")
        val leaf = asPathLike(node = root.children[0])

        // Root CTM must be identity — no fit applied by renderTree.
        assertEquals(
            expected = Affine.identity(),
            actual = root.ctm,
            message = "root Container CTM must be identity in viewBox space",
        )

        // Leaf CTM must also be identity (no local transform on the circle).
        assertEquals(
            expected = Affine.identity(),
            actual = leaf.ctm,
            message = "leaf PathLike CTM must be identity in viewBox space",
        )
    }

    @Test
    fun `renderTree output is stable across two calls on the same document`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f)) {
                circle(cx = 100f, cy = 100f, r = 80f)
            }

        val tree1 = VektorPipeline.renderTree(document = doc)
        val tree2 = VektorPipeline.renderTree(document = doc)

        // Both calls must produce structurally identical results.
        assertEquals(expected = 1, actual = tree1.size)
        assertEquals(expected = 1, actual = tree2.size)
        val root1 = asContainer(node = tree1[0])
        val root2 = asContainer(node = tree2[0])
        assertEquals(expected = root1.ctm, actual = root2.ctm, message = "ctm must be deterministic across calls")
        assertEquals(expected = root1.children.size, actual = root2.children.size)
        assertEquals(
            expected = root1.children[0].ctm,
            actual = root2.children[0].ctm,
            message = "leaf ctm must be deterministic",
        )
    }

    @Test
    fun `renderTree ignores the viewBox value — coordinate output is unscaled`() {
        // A document with a large viewBox.  renderTree must NOT scale the
        // tree — canvas-space transform is toCanvas's responsibility.
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 1000f, height = 1000f)) {
                circle(cx = 500f, cy = 500f, r = 100f)
            }
        val tree = VektorPipeline.renderTree(document = doc)
        val root = asContainer(node = tree.single())
        assertEquals(
            expected = Affine.identity(),
            actual = root.ctm,
            message = "renderTree must not apply viewBox scaling to the root CTM",
        )
    }
}
