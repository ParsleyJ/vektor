package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.scene.projection.withCtm
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import com.parsleyj.vektor.build.document

/**
 * Tests for [VektorPipeline.intrinsicBounds] — the tight document content
 * bounds in user (viewBox) space.
 *
 * Contract: returns the union of every projected, stroke-aware node box
 * mapped through its CTM. An empty document (nothing projects to content)
 * returns `Rect(0, 0, 0, 0)`.
 */
class SvgDocumentBoundsTest {
    // ---- empty document → zero rect ---------------------------------------------

    /**
     * A document whose SVG root carries no renderable children projects to
     * an empty tree. The fold over an empty list returns the seed
     * `Rect(0, 0, 0, 0)`.
     *
     * Uses [SvgDocument.placeholder] which has `viewBox = null` and no children.
     */
    @Test
    fun `intrinsicBounds - empty document returns Rect 0 0 0 0`() {
        val doc = SvgDocument.placeholder()
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 0f, height = 0f),
            actual = VektorPipeline.intrinsicBounds(document = doc),
        )
    }

    // ---- one-shape doc, no stroke → tight shape box ----------------------------

    /**
     * A single `<rect x=10 y=20 width=30 height=40>` with no stroke and an
     * identity viewBox. The rect projects to exactly `Rect(10, 20, 30, 40)`.
     * `intrinsicBounds()` must return that exact box.
     *
     * viewBox = Rect(0, 0, 100, 100) — arbitrary, identity CTM at projection.
     */
    @Test
    fun `intrinsicBounds - single no-stroke rect returns its exact geometry box`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                    rect(
                        x = 10f,
                        y = 20f,
                        width = 30f,
                        height = 40f,
                        // no stroke — default Paint.None
                    )
                }
            }

        val bounds = VektorPipeline.intrinsicBounds(document = doc)

        assertCloseTo(expected = 10f, actual = bounds.x, epsilon = 1e-3f, message = "left")
        assertCloseTo(expected = 20f, actual = bounds.y, epsilon = 1e-3f, message = "top")
        assertCloseTo(expected = 40f, actual = bounds.right, epsilon = 1e-3f, message = "right")
        assertCloseTo(expected = 60f, actual = bounds.bottom, epsilon = 1e-3f, message = "bottom")
    }

    // ---- one-shape doc with stroke → outset by hw on all sides ------------------

    /**
     * Same rect with `stroke-width = 4` (hw = 2) and default miter join (limit 4).
     *
     * The half-width envelope outsets the rect by hw = 2 on every side:
     *   x = 10 − 2 = 8,  y = 20 − 2 = 18,  right = 40 + 2 = 42,  bottom = 60 + 2 = 62.
     *   ⟹  Rect(8, 18, 34, 44).
     *
     * Rectangle corners are 90°; miter ratio = √2 ≈ 1.41 ≤ miterLimit 4, so
     * the miter IS kept.  However this test explicitly pins only the hw envelope
     * (`Rect(8,18,34,44)`) to avoid over-pinning the miter-spike geometry of
     * rectangular corners.
     *
     * This assertion is at the envelope — the bounds must be at LEAST this wide.
     * We assert with ≤ for each edge (the real box may be larger due to corner
     * miters, but must never shrink below the hw envelope).
     */
    @Test
    fun `intrinsicBounds - stroked rect bounds at least hw envelope`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                    rect(
                        x = 10f,
                        y = 20f,
                        width = 30f,
                        height = 40f,
                        style =
                            Style(
                                stroke = Paint.Solid(color = TestColors.BLACK),
                                strokeWidth = 4f,
                                // default lineJoin = Miter, miterLimit = 4 (SVG initial values)
                            ),
                    )
                }
            }

        val bounds = VektorPipeline.intrinsicBounds(document = doc)
        val hw = 2f // strokeWidth / 2

        // Each edge must be at least hw outset from the geometry (may be further
        // for miter corners, but not closer).
        if (bounds.x > 10f - hw + 1e-3f) {
            throw AssertionError(
                "left edge ${bounds.x} must be ≤ ${10f - hw} (hw envelope); stroked bounds too narrow",
            )
        }
        if (bounds.y > 20f - hw + 1e-3f) {
            throw AssertionError(
                "top edge ${bounds.y} must be ≤ ${20f - hw} (hw envelope); stroked bounds too narrow",
            )
        }
        if (bounds.right < 40f + hw - 1e-3f) {
            throw AssertionError(
                "right edge ${bounds.right} must be ≥ ${40f + hw} (hw envelope); stroked bounds too narrow",
            )
        }
        if (bounds.bottom < 60f + hw - 1e-3f) {
            throw AssertionError(
                "bottom edge ${bounds.bottom} must be ≥ ${60f + hw} (hw envelope); stroked bounds too narrow",
            )
        }
    }

    // ---- DSL doc with two shapes → union of both boxes --------------------------

    /**
     * Two no-stroke rects side by side:
     *   rect A = Rect(0, 0, 10, 10)
     *   rect B = Rect(20, 0, 10, 10)
     * Their union is Rect(0, 0, 30, 10).
     * intrinsicBounds() must return the union, not either shape alone.
     */
    @Test
    fun `intrinsicBounds - two shapes returns union of their boxes`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    rect(x = 20f, y = 0f, width = 10f, height = 10f)
                }
            }

        val bounds = VektorPipeline.intrinsicBounds(document = doc)

        assertCloseTo(expected = 0f, actual = bounds.x, epsilon = 1e-3f, message = "left (union)")
        assertCloseTo(expected = 0f, actual = bounds.y, epsilon = 1e-3f, message = "top (union)")
        assertCloseTo(expected = 30f, actual = bounds.right, epsilon = 1e-3f, message = "right (union)")
        assertCloseTo(expected = 10f, actual = bounds.bottom, epsilon = 1e-3f, message = "bottom (union)")
    }

    @Test
    fun `intrinsicBounds measures the geometry projected by the injected pipeline`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                    rect(x = 10f, y = 20f, width = 30f, height = 40f)
                }
            }
        val geometry = BasicShapesProjectGeometry()
        val shift = Affine.translate(tx = 40f, ty = 60f)
        val shiftedGeometry =
            ProjectGeometry { document, viewport, onIssue ->
                geometry(
                    doc = document,
                    viewport = viewport,
                    onIssue = onIssue,
                ).map { it.withCtm(ctm = shift * it.ctm) }
            }
        val pipeline =
            VektorPipeline(
                expandUses = InliningExpandUses(),
                cascadeStyle = InheritingCascadeStyle(),
                projectGeometry = shiftedGeometry,
                fitToCanvas = RootFitToCanvas(),
            )

        assertEquals(
            expected = Rect(x = 50f, y = 80f, width = 30f, height = 40f),
            actual = pipeline.intrinsicBounds(document = doc),
        )
    }
}
