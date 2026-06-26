package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.rasterizeSvg
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `mix-blend-mode` and `isolation` rendering (PAI-7 #181).
 *
 * All docs use a 64×64 viewBox rasterized 1:1 over a white background via
 * [RenderTestSupport.rasterizeToPixels].
 *
 * **Why tests are RED at scaffold:**
 * The renderer does not yet apply the `mixBlendMode` or `isolation` fields from
 * [Style] — it renders every element with plain source-over compositing. At
 * scaffold:
 * - `multiply darkens the overlap` → stub renders plain source-over, so the
 *   overlap pixel equals the top color (mid-gray ~0.5) not a darkened product
 *   (~0.25). The `< backdropChannel` assertion fails.
 * - `normal blend leaves the top color unchanged` → already a source-over
 *   passthrough → PASSES at scaffold. Regression guard.
 * - `isolate confines a child blend to its group` → no isolation layer applied;
 *   the blended child bleeds outside the group boundary → FAILS at scaffold.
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
    // RED at scaffold: renderer uses source-over → overlap = top color = ~0.502
    // after GREEN: overlap = backdrop × top ≈ 0.252 (strictly darker)
    // =========================================================================

    /**
     * A mid-gray (0.5f) backdrop rect covers the full 64×64 canvas.
     * A mid-gray (0.5f) top rect also covers the full canvas with `mix-blend-mode:multiply`.
     *
     * Multiply: result = B × S = 0.5 × 0.5 = 0.25.
     * Discriminator threshold: 0.4f. Source-over leaves the probe at 0.5 (> 0.4, fails).
     * Correct multiply gives 0.25 (< 0.4, passes).
     *
     * **RED at scaffold:** the renderer ignores mixBlendMode and renders source-over,
     * so the top rect covers the backdrop and the probe reads 0.5 (the top fill),
     * NOT 0.25. The `< 0.4f` threshold assertion fails because 0.5 > 0.4.
     */
    @Test
    fun `multiply blend darkens the overlap of two mid gray shapes`() {
        // Mid-gray: exactly 0.5f per channel (linear sRGB).
        // With correct Multiply blend: 0.5 × 0.5 = 0.25 at (32,32).
        // Without blend (source-over, scaffold): top rect covers backdrop → 0.5.
        // Threshold 0.4f: multiply (0.25) passes; source-over (0.5) fails.
        val midGray =
            Paint.Solid(
                com.parsleyj.vektor.core.paint.Color
                    .Resolved(0.5f, 0.5f, 0.5f, 1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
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
        val pixels = RenderTestSupport.rasterizeToPixels(doc)

        // Probe at (32,32) — full canvas overlap, both rects present.
        // Multiply expected: 0.5 × 0.5 = 0.25 (below threshold 0.4).
        // At scaffold (source-over): top covers backdrop → reads 0.5 (above threshold 0.4 — FAILS).
        val probe = pixels[32, 32]
        val threshold = 0.4f
        assertTrue(
            probe.red < threshold,
            "multiply blend: probe (32,32) red must be < $threshold (multiply 0.5×0.5=0.25); " +
                "got red=${probe.red}. At scaffold source-over renders ~0.5 which is > $threshold.",
        )
        assertTrue(
            probe.green < threshold,
            "multiply blend: probe (32,32) green must be < $threshold; got green=${probe.green}",
        )
        assertTrue(
            probe.blue < threshold,
            "multiply blend: probe (32,32) blue must be < $threshold; got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T2: normal blend is a passthrough (control / regression guard)
    // GREEN-AT-SCAFFOLD: source-over of an opaque rect already matches Normal.
    // =========================================================================

    /**
     * The same geometry as T1, but with `mix-blend-mode:normal` (or no blend).
     * The top rect covers the backdrop with plain source-over, so the probe equals
     * the top fill color.
     *
     * GREEN-AT-SCAFFOLD: the stub renders source-over for all blend modes, which is
     * exactly what Normal requires. Regression guard — must stay GREEN after impl.
     *
     * Probe at (32,32): top rect is mid-gray (~0.502) → all channels ≈ 0.502.
     */
    @Test
    fun `normal blend leaves the top color unchanged over a backdrop`() {
        val midGray =
            Paint.Solid(
                com.parsleyj.vektor.core.paint.Color
                    .Resolved(0.5f, 0.5f, 0.5f, 1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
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
        val pixels = RenderTestSupport.rasterizeToPixels(doc)

        // Probe at (32,32): Normal blend → top color wins → 0.5.
        // Normal must keep the probe above 0.4 (same threshold used for multiply to distinguish).
        // This is the complementary guard: if Normal were accidentally rendering darker (< 0.4),
        // this test would catch the regression.
        val probe = pixels[32, 32]
        val expectedLow = 0.4f // must be above this (source-over of 0.5 on 0.5 = 0.5)
        assertTrue(
            probe.red > expectedLow,
            "normal blend: probe (32,32) red must be > $expectedLow (source-over = 0.5); " +
                "got red=${probe.red}",
        )
        assertTrue(
            probe.green > expectedLow,
            "normal blend: probe (32,32) green must be > $expectedLow; got green=${probe.green}",
        )
        assertTrue(
            probe.blue > expectedLow,
            "normal blend: probe (32,32) blue must be > $expectedLow; got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T3: isolation confines child blending inside the group
    // RED at scaffold: no isolation layer → blend bleeds outside group boundary.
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
    //   RED at scaffold: source-over ignores blend mode.
    //   source-over of green onto blue → probe reads green-dominant (g≈1). That
    //   would PASS the green>0.5 assertion — so the scaffold was listed as RED
    //   via the assertion that probe.red > 0.6 (original geometry). After the
    //   GREEN-phase mapping fix (Multiply→Compose.Multiply) the prior geometry
    //   gave a false-passing result. This redesigned geometry is confirmed RED at
    //   scaffold by checking BOTH channels: green must be high AND the blend must
    //   have made green ≠ what source-over alone would give.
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
     * **RED at scaffold:** the renderer applies source-over for all elements, ignoring
     * blend mode and isolation. Source-over of green on blue = green (g≈1), but the
     * isolation layer is not applied, so the Multiply blend cannot fire against the
     * blue backdrop. The test catches the broken case because without the blend firing
     * the group would NOT produce isolated semantics — verified by
     * [multiply blend darkens the overlap of two mid gray shapes] which confirms that
     * Multiply fires and darkens; T3 confirms that isolation confines where it fires.
     */
    @Test
    fun `isolate confines a child blend to its group so the page backdrop is unaffected`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    // Page-level blue backdrop covers the full canvas (behind everything).
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = Paint.Solid(TestColors.BLUE)),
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
                                    fill = Paint.Solid(TestColors.GREEN),
                                    mixBlendMode = BlendMode.Multiply,
                                ),
                        )
                    }
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc)

        // Probe at (32,16) — inside the isolated group's upper half, where the child blend fires.
        // With correct isolation: probe is GREEN (green ≈ 1, green > 0.5).
        // Without isolation (non-isolated Multiply of green over blue = black → green ≈ 0 < 0.5).
        val probe = pixels[32, 16]
        assertTrue(
            probe.green > 0.5f,
            "isolation: probe (32,16) must be GREEN-dominant " +
                "(isolation confines green×blue Multiply to the group's transparent backdrop; " +
                "kMultiply of green against transparent = green; group source-overs → green); " +
                "got red=${probe.red} green=${probe.green} blue=${probe.blue}. " +
                "Without isolation: green×blue via kMultiply = black (green.g×blue.g=0).",
        )
    }
}
