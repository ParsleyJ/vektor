package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `feMorphology` rendering.
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]) over a white background.
 * Fixtures mirror [FeOffsetRenderTest]: [Build.document] DSL,
 * [TestColors] palette, coarse pixel-presence assertions.
 *
 * **What this class exercises:**
 * - `makeErode`/`makeDilate` (Skiko) — a built [RenderEffectSpec.Morphology]
 *   with rx > 0 && ry > 0 actually erodes/dilates the rendered content.
 * - The rx ≤ 0 || ry ≤ 0 disable-guard — zero/negative radius renders
 *   unchanged.
 * - `spreadPadding` outsets the VeKTor `Container.bounds` by the kernel radius;
 *   the bounds-outset assertions live in [FeMorphologyProjectionTest].
 *
 * **Why the pixel probes cannot witness the bounds outset:** When Skia receives a
 * `saveLayer(bounds, paint)` where `paint.imageFilter` is non-null (makeDilate),
 * Skia internally expands the backing layer surface to accommodate the filter's
 * spread, regardless of the bounds hint. The dilated fringe therefore appears at
 * the correct pixels whatever `spreadPadding` returns — the outset matters for
 * `Container.bounds` (projection layer), not for the Skia rasterization, so all four
 * render tests are forward locks that verify the correct pixel effects are wired.
 *
 * **Forward locks:** T1 (dilate pixel presence, Skia expands layer), T2 (erode
 * shrinks), T3 (zero radius no-op), T4 (negative radius no-op).
 */
class FeMorphologyRenderTest {
    // ---- T1: dilate pixel presence (forward lock — Skia expands the layer) -----

    /**
     * A 20×20 blue rect at (22, 22) inside a 64×64 canvas.
     * Filtered by `feMorphology(operator=dilate, radius=8)`.
     *
     * - Original rect occupies x=[22,42], y=[22,42].
     * - Dilate grows the content by 8 px on every side; grown rect: x=[14,50], y=[14,50].
     * - We sample at (14, 32): 8 pixels outside the original rect left edge,
     *   but inside the dilated fringe.
     *
     * FORWARD LOCK: Skia automatically expands the backing layer when an
     * ImageFilter is in use, so the dilated fringe at x=14 is visible
     * independently of `spreadPadding`. Acts as a regression guard that
     * `makeDilate` is correctly wired. The bounds-outset assertions live in
     * [FeMorphologyProjectionTest].
     *
     * Discriminator: blue fill has R=0, so `red < 0.3` distinguishes it from
     * white background (R=1). `blue > 0.7` confirms the fill is present.
     */
    @Test
    fun `feMorphology dilate grows an opaque shape past its original edge`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 22f,
                        y = 22f,
                        width = 20f,
                        height = 20f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.BLUE),
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.Morphology(
                                                    operator = MorphologyOperator.Dilate,
                                                    radiusX = 8f,
                                                    radiusY = 8f,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // x=14 is 8 px outside the original rect left edge (x=22) but 1 px inside
        // the dilated fringe left edge (14). y=32 is the rect centre row.
        // A layer right-clipped at x=22 leaves (14,32) white background (R=1, G=1, B=1);
        // a layer extended left by rx=8 makes (14,32) blue fill (R=0, G=0, B=1).
        // Discriminator: red (R=1 for white, R=0 for blue) — assert R < 0.3.
        val sample = px[14, 32]
        assertTrue(
            actual = sample.red < 0.3f,
            message =
                "dilate clip test: pixel (14,32) must have low red (blue fill present, not white); " +
                    "got red=${sample.red} at $sample",
        )
        assertTrue(
            actual = sample.blue > 0.7f,
            message =
                "dilate clip test: pixel (14,32) must have high blue (dilated fringe); " +
                    "got blue=${sample.blue} at $sample",
        )
    }

    // ---- T2: erode shrinks an opaque shape (forward lock) --------------------

    /**
     * A 30×30 red rect at (17, 17); filtered by `feMorphology(Erode, radius=6)`.
     *
     * Erode thins the source by 6 px on every side, so the original fringe
     * (the outermost 6 px ring) is removed. Sample at (18, 32): 1 pixel inside
     * the original rect left edge (x=17), but within the 6-px erode zone.
     * After erode, the fringe at x=18 should be gone → white background
     * (R=1, G=1, B=1). The discriminator for "gone → white" is `green > 0.7`:
     * the red fill has G=0, the white background has G=1.
     *
     * Centre of the rect (32,32) is 15 px from every edge → survives a 6-px
     * erode and must remain red (R=1, G=0, B=0).
     *
     * FORWARD LOCK: erode needs no bounds outset (content shrinks inward).
     * Acts as a regression guard that the erode effect is actually applied.
     */
    @Test
    fun `feMorphology erode shrinks an opaque shape`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "erode",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Erode,
                                    radiusX = 6f,
                                    radiusY = 6f,
                                ),
                            ),
                    )
                    rect(
                        x = 17f,
                        y = 17f,
                        width = 30f,
                        height = 30f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter = FilterValue.Ref(id = "erode"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // x=18 is 1 px inside original left edge (x=17), within the 6-px erode zone.
        // After erode this pixel is gone → white background (R=1, G=1, B=1).
        // Discriminator: G > 0.7 (white has G=1; red fill has G=0).
        val eroded = px[18, 32]
        assertTrue(
            actual = eroded.green > 0.7f,
            message =
                "erode: pixel (18,32) near original edge must be eroded away (white background, high green); " +
                    "got green=${eroded.green} at $eroded",
        )
        // Centre of the rect (32,32) is 15 px from every edge → survives a 6-px erode.
        val centre = px[32, 32]
        assertTrue(
            actual = centre.red > 0.7f,
            message =
                "erode: pixel (32,32) at rect centre must remain red; " +
                    "got red=${centre.red} at $centre",
        )
        assertTrue(
            actual = centre.green < 0.3f,
            message =
                "erode: pixel (32,32) at rect centre must have low green (red fill, not white); " +
                    "got green=${centre.green} at $centre",
        )
    }

    // ---- T3: zero radius leaves source unchanged (forward lock) --------------

    /**
     * A red rect filtered by `feMorphology(Dilate, radius=0)`.
     *
     * Zero radius triggers the disable-guard (rx ≤ 0 || ry ≤ 0 → draw children
     * unchanged), so the original rect must be visible unmodified.
     *
     * FORWARD LOCK: pins the disable-guard.
     */
    @Test
    fun `feMorphology with zero radius leaves the source unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "zero-morph",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Dilate,
                                    radiusX = 0f,
                                    radiusY = 0f,
                                ),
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
                                filter = FilterValue.Ref(id = "zero-morph"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        val centre = px[32, 32]
        assertTrue(
            actual = centre.red > 0.7f,
            message = "zero-radius: centre pixel must remain red (no-op filter); got $centre",
        )
        assertTrue(
            actual = centre.green < 0.3f,
            message = "zero-radius: centre pixel must have low green; got $centre",
        )
    }

    // ---- T4: negative radius leaves source unchanged (forward lock) ----------

    /**
     * A red rect filtered by `feMorphology(Erode, radius=-3)`.
     *
     * Negative radius also triggers the disable-guard (rx ≤ 0 || ry ≤ 0 →
     * draw children unchanged), so the original rect must be visible unmodified.
     *
     * FORWARD LOCK: complements T3 by covering the negative-sign path of the
     * same disable-guard.
     */
    @Test
    fun `feMorphology with negative radius leaves the source unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "neg-morph",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Morphology(
                                    operator = MorphologyOperator.Erode,
                                    radiusX = -3f,
                                    radiusY = -3f,
                                ),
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
                                filter = FilterValue.Ref(id = "neg-morph"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        val centre = px[32, 32]
        assertTrue(
            actual = centre.red > 0.7f,
            message = "negative-radius: centre pixel must remain red (no-op filter); got $centre",
        )
        assertTrue(
            actual = centre.green < 0.3f,
            message = "negative-radius: centre pixel must have low green; got $centre",
        )
    }
}
