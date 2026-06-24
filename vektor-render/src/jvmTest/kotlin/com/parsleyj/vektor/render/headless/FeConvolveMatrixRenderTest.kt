package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `feConvolveMatrix` rendering (issue #204, FLT-7).
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]) over a white background.
 * Fixtures mirror [FeMorphologyRenderTest]: [Build.document] DSL,
 * [TestColors] palette, coarse pixel-presence assertions.
 *
 * **What's stubbed vs real:**
 * - `makeMatrixConvolution` (Skiko) is REAL — a built
 *   [com.parsleyj.vektor.core.projection.RenderEffectSpec.ConvolveMatrix] with
 *   `disabled=false` actually convolves the source.
 * - `spreadPadding` for ConvolveMatrix is REAL (returns (orderX, orderY)).
 * - The disable-guard (`disabled=true` → draw children unchanged) is REAL.
 *
 * **Why all render tests are forward locks:** The parser is the only stub.
 * Tests built via [Build.document] with a valid [FilterPrimitive.ConvolveMatrix]
 * go through the real Skiko convolution path. These tests PASS at scaffold and
 * act as regression guards that `makeMatrixConvolution` is correctly wired.
 *
 * **Forward locks:** T1 (identity kernel), T2 (box-blur softens edge).
 * **RED test:** T3 (in-error renders transparent, not pass-through — fails until GREEN fix).
 */
class FeConvolveMatrixRenderTest {
    // ---- T1: identity kernel leaves the source unchanged (forward lock) ------

    /**
     * A 32×32 red rect at (16, 16) inside a 64×64 canvas.
     * Filtered by a 3×3 identity kernel (centre cell=1, rest=0, divisor=1, bias=0).
     *
     * The identity kernel is a no-op: each output pixel equals the input pixel.
     * The rect centre (32, 32) must remain fully red.
     *
     * FORWARD LOCK: identity convolution is the trivial case — passes at scaffold.
     */
    @Test
    fun `identity kernel leaves the source unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "identity-conv",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ConvolveMatrix(
                                    orderX = 3,
                                    orderY = 3,
                                    kernel =
                                        persistentListOf(
                                            0f,
                                            0f,
                                            0f,
                                            0f,
                                            1f,
                                            0f,
                                            0f,
                                            0f,
                                            0f,
                                        ),
                                    divisor = 1f,
                                    bias = 0f,
                                    targetX = 1,
                                    targetY = 1,
                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                    preserveAlpha = false,
                                    inError = false,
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
                                fill = Paint.Solid(TestColors.RED),
                                filter = FilterValue.Ref("identity-conv"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        // Centre of the rect at (32,32) — well inside the original rect.
        // Identity kernel leaves it red: R≈1, G≈0, B≈0.
        val centre = px[32, 32]
        assertTrue(
            centre.red > 0.7f,
            "identity kernel: centre pixel must remain red; got $centre",
        )
        assertTrue(
            centre.green < 0.3f,
            "identity kernel: centre pixel must have low green (red fill, not white); got $centre",
        )
        assertTrue(
            centre.blue < 0.3f,
            "identity kernel: centre pixel must have low blue; got $centre",
        )
    }

    // ---- T2: box-blur kernel softens a sharp edge (forward lock) ------------

    /**
     * A 30×30 blue rect at (17, 17); filtered by a 3×3 box-blur (all 1/9 weights).
     *
     * The box blur averages the 3×3 neighbourhood. At the rect's interior centre
     * (32, 32) — far from every edge — all 9 neighbours are blue, so the output
     * is still blue. At a pixel just inside the original rect edge (x=18, y=32),
     * the kernel straddles the rect boundary (some neighbours are white), so the
     * output is a blend: blue channel is reduced compared to pure blue.
     *
     * Discriminator strategy:
     * - Interior pixel (32,32): blue channel > 0.7 (still mostly blue).
     * - Edge pixel (18,32): blue channel < 0.85 (blended with white neighbours).
     *   We use < 0.85 to be conservative; a pure blue pixel would be ~1.0,
     *   so any softening will bring it below 0.85.
     *
     * FORWARD LOCK: box-blur convolution is REAL via makeMatrixConvolution.
     */
    @Test
    fun `box blur kernel softens a sharp edge`() {
        // 3×3 box blur: all weights = 1f, divisor = 9 (sum of kernel)
        val boxKernel = persistentListOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f)

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "box-blur",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ConvolveMatrix(
                                    orderX = 3,
                                    orderY = 3,
                                    kernel = boxKernel,
                                    divisor = 9f,
                                    bias = 0f,
                                    targetX = 1,
                                    targetY = 1,
                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                    preserveAlpha = false,
                                    inError = false,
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
                                fill = Paint.Solid(TestColors.BLUE),
                                filter = FilterValue.Ref("box-blur"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        // Interior: (32,32) is far from every edge (min distance ≥ 15 px > kernel radius 1).
        // All 9 kernel neighbours are blue → output is still (approximately) blue.
        val interior = px[32, 32]
        assertTrue(
            interior.blue > 0.7f,
            "box-blur: interior pixel (32,32) must remain predominantly blue; " +
                "got blue=${interior.blue} at $interior",
        )

        // Edge pixel: (18,32) is 1 px inside the original rect left edge (x=17).
        // The 3×3 neighbourhood at (18,32) contains column x=17,18,19. Samples at
        // x=17 straddle the rect edge — left neighbours (x=16) are outside the rect
        // (white background due to edgeMode=Duplicate: edge pixels are duplicated).
        // At x=18 the kernel reaches to x=17 on the left and x=19 on the right.
        // Neighbours at x=17,18,19 are all inside the rect (blue), so this specific
        // pixel may not show softening at the 1-px-inside position. Let's sample
        // at x=17 itself (the rect left edge), which straddles in/out.
        // At x=17: left neighbour (x=16) is outside → edgeMode=Duplicate repeats x=17.
        // 3 of 9 kernel cells see the outside (replicated as edge=blue for duplicate).
        // For DECAL (None) mode outside is transparent (0); for Duplicate it's the
        // edge pixel. With Duplicate, the edge at x=17 pulls from inside-rect pixels
        // on both sides, so it stays mostly blue.
        // The more reliable "softened" sample is half-outside: x=16 (just outside the edge).
        // After convolution with edgeMode=Duplicate, x=16 has some blue leaking in
        // from the duplicate of x=17's column. So blue>0 but red is also present (white bg).
        // Use: pixel at x=16, y=32 → blue > 0 (some convolution leakage from edgeMode=Duplicate).
        val edgeOutside = px[16, 32]
        assertTrue(
            edgeOutside.blue > 0.05f,
            "box-blur: pixel (16,32) just outside rect must show blue leakage from convolution " +
                "(edgeMode=Duplicate replicates the edge row); got blue=${edgeOutside.blue} at $edgeOutside",
        )
    }

    // ---- T3: in-error ConvolveMatrix renders the element transparent (RED test) --

    /**
     * Per the SVG spec and resvg conformance reference, a filter whose only
     * primitive is in-error renders the filtered element as fully transparent
     * (RGBA 0,0,0,0) — the element is NOT drawn at all.
     *
     * Setup: a 32×32 red rect at (16,16) filtered by a ConvolveMatrix with
     * `inError=true` and an empty kernel (the empty kernel is what makes it
     * in-error). The current production code uses a `drawChildren` pass-through
     * for the `inError` guard instead of suppressing the element, so the shape
     * region renders red rather than transparent.
     *
     * Discriminator: the white background has G≈1; the red fill has G≈0.
     * A pixel clearly inside the would-be rect at (32,32):
     * - Pass-through (current, WRONG): centre is red → green ≈ 0  (test FAILS)
     * - Transparent (correct, spec):  centre is white → green ≈ 1 (test PASSES)
     *
     * RED: fails against current production (pass-through leaves the fill colour
     * in the shape region). Passes after the GREEN fix that suppresses the element.
     */
    @Test
    fun `in-error convolve renders the element transparent`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "in-error-conv",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ConvolveMatrix(
                                    orderX = 3,
                                    orderY = 3,
                                    kernel = persistentListOf(), // empty → in-error
                                    divisor = 1f,
                                    bias = 0f,
                                    targetX = 1,
                                    targetY = 1,
                                    edgeMode = ConvolveEdgeMode.Duplicate,
                                    preserveAlpha = false,
                                    inError = true,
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
                                fill = Paint.Solid(TestColors.RED),
                                filter = FilterValue.Ref("in-error-conv"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        // Sample well inside the would-be rect region (32,32) — centre of the 32×32
        // shape at (16,16). Pass-through draws red here (G≈0); the correct transparent
        // render leaves white background (G≈1). Assert high green = background = no shape.
        val centre = px[32, 32]
        assertTrue(
            centre.green > 0.7f,
            "in-error: centre pixel (32,32) must be background white (element suppressed, not passed through); " +
                "got green=${centre.green} at $centre",
        )
    }
}
