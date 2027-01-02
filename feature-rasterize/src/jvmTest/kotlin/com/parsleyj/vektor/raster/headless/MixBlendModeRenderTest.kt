package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `mix-blend-mode` and `isolation` rendering.
 *
 * All docs use a 64×64 viewBox rasterized 1:1 over a white background via
 * [RenderTestSupport.rasterizeToPixels].
 *
 * **Geometry notes:**
 *
 * For the multiply / normal tests (T1/T2):
 * - 64×64 canvas, white background. Backdrop rect: x=0,y=0,w=64,h=64, fill=mid-gray (0.5f).
 * - Top rect: x=0,y=0,w=64,h=64, fill=mid-gray (0.5f), mix-blend-mode=multiply.
 * - Both rects cover the entire canvas, so EVERY pixel is in the overlap region.
 * - Probe pixel: (32,32) — canvas centre.
 * - Multiply: result = backdrop × top = 0.5 × 0.5 = 0.25 (significantly darker).
 * - Normal (control): source-over opaque top covers backdrop → result = top = 0.5.
 * - Discriminator threshold: `< 0.4f`. Source-over gives 0.5 (fails), multiply gives 0.25 (passes).
 *
 * For the isolation test (T3):
 * - Canvas 64×64. Page: BLUE full-canvas rect.
 * - Isolated group (upper half, `isolation:isolate`): x=0,y=0,w=64,h=32.
 *   Inside: GREEN rect with `mix-blend-mode:Multiply`.
 * - Skia kMultiply formula (premultiplied): `result = src×dst + src×(1−dst.a) + dst×(1−src.a)`.
 *   WITH isolation: group layer starts transparent (dst=0,0,0,0).
 *     green(0,1,0,1) × transparent: result.g = 0 + 1×1 + 0 = 1 → opaque green.
 *     Isolated group (green) source-overs onto blue → GREEN at probe (32,16).
 *   WITHOUT isolation: green child blends against the composite page (blue, dst=0,0,1,1).
 *     green × blue: result.g = (1×0)+(1×0)+(0×0) = 0 → near-black.
 *     Probe (32,16): green ≈ 0.
 * - Discriminator: `probe.green > 0.5f`.
 */
class MixBlendModeRenderTest {
    // =========================================================================
    // T1: multiply blend DARKENS the overlap
    // Plain source-over would leave overlap = top color ≈ 0.502;
    // multiply gives overlap = backdrop × top ≈ 0.252 (strictly darker)
    // =========================================================================

    /**
     * A mid-gray (0.5f) backdrop rect covers the full 64×64 canvas.
     * A mid-gray (0.5f) top rect also covers the full canvas with `mix-blend-mode:multiply`.
     *
     * Multiply: result = B × S = 0.5 × 0.5 = 0.25.
     * Discriminator threshold: 0.4f. Source-over leaves the probe at 0.5 (> 0.4, fails).
     * Correct multiply gives 0.25 (< 0.4, passes).
     */
    @Test
    fun `multiply blend darkens the overlap of two mid gray shapes`() {
        // Mid-gray: exactly 0.5f per channel (linear sRGB).
        // With correct Multiply blend: 0.5 × 0.5 = 0.25 at (32,32).
        // Without blend (plain source-over): top rect covers backdrop → 0.5.
        // Threshold 0.4f: multiply (0.25) passes; source-over (0.5) fails.
        val midGray =
            Paint.Solid(
                color =
                    com.parsleyj.vektor.document.paint.Color
                        .Resolved(r = 0.5f, g = 0.5f, b = 0.5f, a = 1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    // Backdrop: full-canvas mid-gray rect (no blend mode).
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = midGray),
                    )
                    // Top rect: full-canvas mid-gray with Multiply blend.
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = midGray, mixBlendMode = BlendMode.Multiply),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Probe at (32,32) — full canvas overlap, both rects present.
        // Multiply expected: 0.5 × 0.5 = 0.25 (below threshold 0.4).
        // Plain source-over: top covers backdrop → reads 0.5 (above threshold 0.4 — would FAIL).
        val probe = pixels[32, 32]
        val threshold = 0.4f
        assertTrue(
            actual = probe.red < threshold,
            message =
                "multiply blend: probe (32,32) red must be < $threshold (multiply 0.5×0.5=0.25); " +
                    "got red=${probe.red}. At scaffold source-over renders ~0.5 which is > $threshold.",
        )
        assertTrue(
            actual = probe.green < threshold,
            message = "multiply blend: probe (32,32) green must be < $threshold; got green=${probe.green}",
        )
        assertTrue(
            actual = probe.blue < threshold,
            message = "multiply blend: probe (32,32) blue must be < $threshold; got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T2: normal blend is a passthrough (control / regression guard)
    // Source-over of an opaque rect matches Normal exactly.
    // =========================================================================

    /**
     * The same geometry as T1, but with `mix-blend-mode:normal` (or no blend).
     * The top rect covers the backdrop with plain source-over, so the probe equals
     * the top fill color.
     *
     * Regression guard: plain source-over of an opaque rect is exactly what Normal
     * requires, so a blend-mode change must leave this probe untouched.
     *
     * Probe at (32,32): top rect is mid-gray (~0.502) → all channels ≈ 0.502.
     */
    @Test
    fun `normal blend leaves the top color unchanged over a backdrop`() {
        val midGray =
            Paint.Solid(
                color =
                    com.parsleyj.vektor.document.paint.Color
                        .Resolved(r = 0.5f, g = 0.5f, b = 0.5f, a = 1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    // Backdrop: full-canvas mid-gray.
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = midGray),
                    )
                    // Top rect: full-canvas mid-gray with Normal blend (explicit).
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = midGray, mixBlendMode = BlendMode.Normal),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Probe at (32,32): Normal blend → top color wins → 0.5.
        // Normal must keep the probe above 0.4 (same threshold used for multiply to distinguish).
        // This is the complementary guard: if Normal were accidentally rendering darker (< 0.4),
        // this test would catch the regression.
        val probe = pixels[32, 32]
        val expectedLow = 0.4f // must be above this (source-over of 0.5 on 0.5 = 0.5)
        assertTrue(
            actual = probe.red > expectedLow,
            message =
                "normal blend: probe (32,32) red must be > $expectedLow (source-over = 0.5); " +
                    "got red=${probe.red}",
        )
        assertTrue(
            actual = probe.green > expectedLow,
            message = "normal blend: probe (32,32) green must be > $expectedLow; got green=${probe.green}",
        )
        assertTrue(
            actual = probe.blue > expectedLow,
            message = "normal blend: probe (32,32) blue must be > $expectedLow; got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T3: isolation confines child blending inside the group
    // Without an isolation layer the blend bleeds outside the group boundary.
    //
    // Geometry:
    //   Canvas: 64×64 (white background from rasterizer).
    //   Page-level BLUE rect: x=0,y=0,w=64,h=64 (full canvas, behind all).
    //   Isolated group (upper half, isolation=isolate): x=0,y=0,w=64,h=32.
    //     Child rect (Multiply blend, GREEN fill): x=0,y=0,w=64,h=32.
    //
    //   Compose Multiply (Skia kMultiply) formula (premultiplied):
    //     result = src × dst + src × (1 − dst.a) + dst × (1 − src.a)
    //
    //   WITH isolation: the group's saveLayer starts transparent (alpha=0).
    //     green(0,1,0,1) × transparent(0,0,0,0):
    //       result.g = (1×0) + (1×1) + (0×0) = 1  → opaque green.
    //     Isolated group (opaque green) source-overs onto blue → GREEN at probe.
    //     Probe (32,16): green ≈ 1.
    //
    //   WITHOUT isolation: green child blends against the composite page (blue).
    //     green(0,1,0,1) × blue(0,0,1,1):
    //       result.g = (1×0) + (1×0) + (0×0) = 0 → near-black.
    //     Probe (32,16): green ≈ 0.
    //
    //   Discriminator: probe.green > 0.5 passes only with correct isolation.
    //
    //   Canonical discriminating assertion: with correct isolation the probe is
    //   GREEN (g≈1); without isolation the probe is BLACK (g≈0). Threshold 0.5
    //   cleanly separates them regardless of sub-pixel rounding.
    // =========================================================================

    /**
     * An isolated group (upper half) contains a Multiply-blended green rect over a blue page.
     *
     * With `isolation:isolate` the group's saveLayer starts transparent. The green child
     * Multiply-blends against transparent via Skia kMultiply → result is opaque green.
     * The group source-overs onto the blue page → the probe reads green.
     *
     * Without isolation the green child blends directly against the blue page:
     * green × blue = black (green.g×blue.g = 1×0 = 0, green.r×blue.r = 0, green.b×blue.b = 0).
     *
     * Read this probe together with
     * [multiply blend darkens the overlap of two mid gray shapes], which confirms that
     * Multiply fires and darkens; T3 confirms that isolation confines where it fires.
     */
    @Test
    fun `isolate confines a child blend to its group so the page backdrop is unaffected`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    // Page-level blue backdrop covers the full canvas (behind everything).
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = Paint.Solid(color = TestColors.BLUE)),
                    )
                    // Isolated group in the upper half (y=0..32).
                    // isolation:isolate forces an offscreen layer starting transparent.
                    g(
                        style = Style(isolation = Isolation.ISOLATE),
                    ) {
                        // Green rect filling the group area, Multiply blend.
                        // With isolation: green × transparent-black = green (kMultiply formula).
                        //   Isolated group (green) source-overs onto blue → GREEN at probe.
                        // Without isolation: green × blue = black (green.g × blue.g = 0).
                        //   Probe reads near-black (g ≈ 0).
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 32f,
                            style =
                                Style(
                                    fill = Paint.Solid(color = TestColors.GREEN),
                                    mixBlendMode = BlendMode.Multiply,
                                ),
                        )
                    }
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Probe at (32,16) — inside the isolated group's upper half, where the child blend fires.
        // With correct isolation: probe is GREEN (green ≈ 1, green > 0.5).
        // Without isolation (non-isolated Multiply of green over blue = black → green ≈ 0 < 0.5).
        val probe = pixels[32, 16]
        assertTrue(
            actual = probe.green > 0.5f,
            message =
                "isolation: probe (32,16) must be GREEN-dominant " +
                    "(isolation confines green×blue Multiply to the group's transparent backdrop; " +
                    "kMultiply of green against transparent = green; group source-overs → green); " +
                    "got red=${probe.red} green=${probe.green} blue=${probe.blue}. " +
                    "Without isolation: green×blue via kMultiply = black (green.g×blue.g=0).",
        )
    }
}
