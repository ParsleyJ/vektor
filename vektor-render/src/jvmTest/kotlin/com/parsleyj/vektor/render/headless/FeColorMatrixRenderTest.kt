package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `feColorMatrix` rendering (issue #197, FLT-2).
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]). Fixtures mirror [FilterRenderTest]:
 * [Build.document] DSL, [TestColors] palette, coarse channel-dominance
 * assertions.
 *
 * **Why these tests fail now:** the stub in [colorMatrixFor] returns identity
 * for `Saturate`, `HueRotate`, and `LuminanceToAlpha`; and the parser stub
 * ignores the `type`/`values` attrs, so even a correct projection never gets
 * the right input from a `parse()` round-trip. For these headless tests the
 * documents are built directly via [Build.document] (bypassing the parser),
 * so the failure is entirely in the projection stub returning identity instead
 * of the spec matrix.
 *
 * **Threshold guidance:** every threshold below is COARSE by design. The
 * stub returns identity (source colour untransformed), so the failure margin
 * is large — a wrong colour channel is dominant vs. the correct one. GREEN
 * implementors should MEASURE actual values during the green phase and may
 * tighten the asserts after measurement, but the tests will flip from RED to
 * GREEN without any threshold changes.
 */
class FeColorMatrixRenderTest {
    // ---- T1: channel-swap matrix R→G ------------------------------------

    /**
     * A red fill through a `type=matrix` that maps R_src → G_out and
     * zeroes R_out: `[0,0,0,0,0, 1,0,0,0,0, 0,0,0,0,0, 0,0,0,1,0]`.
     *
     * Expected output: green-dominant (high G, low R, low B).
     * Stub: identity → red-dominant → FAILS on the green-dominance assertion.
     */
    @Test
    fun `matrix channel swap turns a red fill green`() {
        // R'=0, G'=R_src, B'=0, A'=A
        val swapMatrix =
            persistentListOf(
                0f,
                0f,
                0f,
                0f,
                0f, // R row: zero
                1f,
                0f,
                0f,
                0f,
                0f, // G row: G' = R_src
                0f,
                0f,
                0f,
                0f,
                0f, // B row: zero
                0f,
                0f,
                0f,
                1f,
                0f, // A row: pass-through
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "swap",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ColorMatrix(ColorMatrixType.Matrix(swapMatrix)),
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
                                filter = FilterValue.Ref("swap"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)

        // Centre of the rect (32,32) — expected GREEN dominant.
        val centre = px[32, 32]

        // Stub leaves it red; the real impl must make it green.
        assertTrue(
            centre.green > 0.7f,
            "channel-swap: centre pixel must be green-dominant; got $centre",
        )
        assertTrue(
            centre.red < 0.3f,
            "channel-swap: centre pixel must have low red; got $centre",
        )
    }

    // ---- T2: saturate=0 desaturates to grey -----------------------------

    /**
     * A green fill (R=0, G=1, B=0) through `type=saturate values=0`.
     *
     * `type=saturate` with s=0 collapses all three RGB rows to the luminance weights
     * [0.213, 0.715, 0.072], so every channel receives the same weighted sum of the
     * input — producing equal R', G', B' (grey). The spread across channels must
     * therefore be low (< 0.15).
     *
     * Stub: identity → G dominant, R and B low → FAILS on the channel-spread assertion.
     */
    @Test
    fun `saturate zero desaturates a fill toward grey`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "desaturate",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ColorMatrix(ColorMatrixType.Saturate(0f)),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(TestColors.GREEN),
                                filter = FilterValue.Ref("desaturate"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)

        val centre = px[32, 32]
        // After desaturation (s=0) a pure green input becomes a neutral grey:
        // R'≈0.715, G'≈0.715, B'≈0.715 on a pure green source.
        // Assert all three channels are within 0.15 of each other (coarse "grey-ish").
        val maxCh = maxOf(centre.red, centre.green, centre.blue)
        val minCh = minOf(centre.red, centre.green, centre.blue)
        assertTrue(
            maxCh - minCh < 0.15f,
            "saturate=0: centre pixel must be near-grey (R≈G≈B); " +
                "got R=${centre.red} G=${centre.green} B=${centre.blue}, spread=${maxCh - minCh}",
        )
        // Stub (identity) leaves it green-dominant: G≈1, R≈0, B≈0 → spread≈1 → FAILs.
        // GREEN: spread will be ≈0.
    }

    // ---- T3: luminanceToAlpha drives fill toward transparency -----------

    /**
     * A dark blue fill (low luminance) through `type=luminanceToAlpha`.
     *
     * The luminanceToAlpha matrix zeroes R, G, B and sets A to luminance.
     * A dark source (low luminance) → low output alpha → content shows
     * through from behind.
     *
     * We render on a red background and assert the output pixel has significant
     * red bleed-through (from the background), confirming the fill went
     * partially transparent.
     *
     * Stub (identity): A stays 1 (opaque) → no bleed-through → FAILS.
     *
     * The background is composited by rasterizeToPixels as `Color.White`
     * by default. We set it to red via onIssue-safe override approach
     * (background parameter).
     *
     * For simplicity we render on a white background but assert on the
     * alpha channel of the output PixelMap which encodes the composited result:
     * - With identity (stub), the dark-blue fill at centre is opaque dark blue:
     *   red ≈ 0, green ≈ 0.
     * - With luminanceToAlpha, the R/G/B channels are zeroed to 0 and alpha
     *   becomes the luminance; the fill composites over the white background,
     *   so the pixel becomes near-white (background shows through for low-alpha pixels).
     *
     * For a DARK BLUE fill (R=0, G=0, B≈0.5): luminance = 0.2125×0 + 0.7154×0 + 0.0721×0.5
     *   ≈ 0.036 → very low alpha → composited pixel ≈ white (high R, G, B).
     *
     * Stub: keeps opaque dark blue (R≈0, G≈0, B≈0.5) at centre → R < 0.3 → FAILS.
     */
    @Test
    fun `luminanceToAlpha drives a fill toward transparency by luminance`() {
        // Dark blue: TestColors.BLUE ≈ (R=0, G=0, B=1) → luminance ≈ 0.072.
        // After luminanceToAlpha: alpha ≈ 0.072, RGB=0 → composites mostly white
        // (background) on white canvas. So R/G/B at centre should all be near-white.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "l2a",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ColorMatrix(ColorMatrixType.LuminanceToAlpha),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(TestColors.BLUE),
                                filter = FilterValue.Ref("l2a"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)

        val centre = px[32, 32]
        // With luminanceToAlpha applied correctly (blue input → luminance≈0.072 →
        // alpha≈0.072 → mostly transparent over white background → centre is near-white):
        // R ≥ 0.85, G ≥ 0.85.
        // Stub (identity): dark-blue fill → R≈0, G≈0 → FAILs on both.
        assertTrue(
            centre.red > 0.7f,
            "luminanceToAlpha: low-luminance fill must yield high red (background shows through); " +
                "got red=${centre.red} at $centre",
        )
        assertTrue(
            centre.green > 0.7f,
            "luminanceToAlpha: low-luminance fill must yield high green (background shows through); " +
                "got green=${centre.green} at $centre",
        )
    }
}
