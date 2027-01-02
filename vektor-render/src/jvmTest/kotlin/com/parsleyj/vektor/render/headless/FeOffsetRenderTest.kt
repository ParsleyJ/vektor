package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `feOffset` rendering.
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]) over a white background.
 * Fixtures mirror [FeColorMatrixRenderTest]: [Build.document] DSL,
 * [TestColors] palette, coarse pixel-presence assertions.
 *
 * **What this class exercises:**
 * - `makeOffset` (Skiko) — a built [RenderEffectSpec.Offset] actually
 *   shifts the rendered content.
 * - `spreadPadding` for `RenderEffectSpec.Offset` returns (abs(dx), abs(dy)),
 *   so the saveLayer rect is outset symmetrically and shifted content falling
 *   outside the original bounds is not clipped.
 *
 * **Why the clip test (T1) is the crux:** the rect is shifted by dx=20 toward
 * the right edge of the original 10×10 bounds. With no outset the saveLayer
 * would clip anything past x=10, so the shifted rect's far-right pixels would
 * land outside the layer and be invisible (white background). With the correct
 * outset (abs(dx)=20 each side → wider layer), those pixels survive and appear
 * red.
 *
 * **Forward locks:** T2 (zero offset) holds trivially; T3 (shift within
 * original bounds) holds even without an outset because the shifted content
 * stays inside the un-outset layer — labelled accordingly.
 */
class FeOffsetRenderTest {
    // ---- T1: clip test — shifted content survives past original bounds ------

    /**
     * A 10×10 red rect starting at x=40, y=27 inside a 64×64 canvas.
     * Filtered by `feOffset(dx=20, dy=0)`.
     *
     * - Original rect occupies x=[40,50], y=[27,37].
     * - Shift: the content moves right by 20, to x=[60,70]. The far right
     *   portion (x=[60,64]) lands beyond the right edge of the canvas but
     *   x=61 (just past the original un-outset bounds right edge at x=50)
     *   should be RED when the outset is correct.
     *
     * Sampling strategy: pixel at (62, 32) is 2 pixels inside the shifted
     * rect's left edge (x=60) and within the 64-wide canvas boundary (x<64).
     * Without outset the saveLayer is clipped at x≈50 (the original bounds
     * right edge), so the offset content at x=62 is invisible (white). With
     * correct outset (abs(dx)=20 padded each side) the saveLayer extends
     * right to cover x=[60,64) and the shifted red rect is present at x=62.
     *
     * The assertion checks that green < 0.3 (i.e. the pixel is red, not white):
     * an outset of (0,0) would clip at the original bounds and leave (62,32)
     * white (red≈1.0 but green≈1.0, blue≈1.0 — i.e. NOT red-only).
     */
    @Test
    fun `feOffset does not clip content shifted toward the bounds edge`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 40f,
                        y = 27f,
                        width = 10f,
                        height = 10f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Offset(dx = 20f, dy = 0f),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // x=62 is 2 pixels inside the shifted rect left edge (original x=40..50, shifted to
        // x=60..70, clipped by canvas at 64). x=62 is within the 64-wide canvas (indices 0..63).
        // A saveLayer right edge at the original x≈50 leaves (62,32) white;
        // the layer extended right by abs(dx)=20 makes (62,32) red.
        val sample = px[62, 32]
        assertTrue(
            actual = sample.red > 0.7f,
            message =
                "feOffset clip test: pixel (62,32) must have high red (shifted rect present); " +
                    "got red=${sample.red} at $sample",
        )
        assertTrue(
            actual = sample.green < 0.3f,
            message =
                "feOffset clip test: pixel (62,32) must have low green (not white background); " +
                    "got green=${sample.green} at $sample",
        )
    }

    // ---- T2: zero offset renders identically — no shift (forward lock) ------

    /**
     * A red rect filtered by `feOffset(dx=0, dy=0)` must leave the rect in
     * place. The rect's original centre pixel must remain red.
     *
     * FORWARD LOCK: a zero offset needs no outset at all; the rect stays
     * inside the original bounds, so rasterization works and the centre pixel
     * is red. Acts as a regression guard.
     */
    @Test
    fun `feOffset with zero offset renders identically to no filter`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "zero-shift",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Offset(dx = 0f, dy = 0f),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter = FilterValue.Ref(id = "zero-shift"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Centre of the rect (32,32) — must stay red with a zero offset.
        val centre = px[32, 32]
        assertTrue(
            actual = centre.red > 0.7f,
            message = "zero-offset: centre pixel must remain red; got $centre",
        )
        assertTrue(
            actual = centre.green < 0.3f,
            message = "zero-offset: centre pixel must have low green; got $centre",
        )
    }

    // ---- T3: shift within bounds is visible at the destination (forward lock) --

    /**
     * A 20×20 red rect at (5,5), shifted by `feOffset(dx=10, dy=10)`.
     * The shifted destination (15..35, 15..35) falls inside the original
     * un-outset bounds (5..25 → padded layer is ≥ 25 wide), so the shifted
     * rect's centre at (25,25) is red regardless of the outset.
     *
     * FORWARD LOCK: the shifted centre remains within the un-outset saveLayer
     * boundary. Acts as a regression guard that the offset is actually applied
     * to the render (makeOffset is wired up).
     */
    @Test
    fun `feOffset shifts a filled rect to the offset location`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "small-shift",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Offset(dx = 10f, dy = 10f),
                            ),
                    )
                    rect(
                        x = 5f,
                        y = 5f,
                        width = 20f,
                        height = 20f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter = FilterValue.Ref(id = "small-shift"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Shifted rect occupies (15..35, 15..35); sample interior at (25,25).
        val shifted = px[25, 25]
        assertTrue(
            actual = shifted.red > 0.7f,
            message = "small-shift: pixel (25,25) must be red (shifted rect interior); got $shifted",
        )
        // Original position centre (15,15) minus the shift: rect started at (5,5)
        // so the original interior (10,10) should now be white (the rect moved away).
        val original = px[10, 10]
        assertTrue(
            actual = original.green > 0.7f,
            message = "small-shift: pixel (10,10) must be near-white (rect shifted away); got $original",
        )
    }
}
