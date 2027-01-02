package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `overflow` on `<symbol>`.
 *
 * ## Geometry
 *
 * Canvas: 64×64. ViewBox: `0 0 64 64` (1:1 mapping).
 * White background.
 *
 * Symbol `<symbol id="s" viewBox="0 0 10 10">` contains a RED oversized rect:
 * `x=-5 y=-5 width=20 height=20`. The rect bleeds outside the 10×10 viewport
 * box in all four directions (5 units per side).
 *
 * The symbol is instantiated via `<use x=20 y=20 width=10 height=10>`, placing
 * the symbol's 10×10 viewport at canvas coordinates (20,20)..(30,30).
 *
 * The oversized RED rect maps to canvas space as:
 *   - Left=20+(-5)=15, Top=20+(-5)=15, Right=20+15=35, Bottom=20+15=35.
 *
 * The symbol viewport clip box (from `width=10 height=10`) clips content to
 * canvas (20,20)..(30,30). Content outside this box bleeds into (15..20) and (30..35).
 *
 * **Probe pixel:** canvas (32, 32).
 *   - In symbol space: (12, 12) — outside the 10×10 viewport, inside the red rect bleed.
 *
 * | case                    | probe (32,32) |
 * |-------------------------|---------------|
 * | default (clip)          | WHITE         |
 * | overflow:visible        | RED           |
 *
 * ## Test structure
 *
 * T1 (guard): directly-constructed default-overflow symbol → probe is WHITE
 *   (clip IS synthesized; null != VISIBLE → red rect is clipped away at the boundary).
 *
 * T2 (guard): directly-constructed `overflow=VISIBLE` symbol → probe is RED
 *   (clip IS suppressed; the construction bypasses the parser so VISIBLE is set directly
 *   in Style and the gate fires correctly).
 *
 * T3: PARSED `overflow="visible"` attribute → probe is RED, proving [parseSvgOverflow]
 *   maps `"visible"` to [Overflow.VISIBLE] → style.overflow is VISIBLE → no clip is
 *   synthesized → the red rect bleeds through.
 */
class SymbolOverflowRenderTest {
    // =========================================================================
    // T1: default overflow (no overflow set) — symbol clips its viewport
    // null != VISIBLE → clip IS synthesized → bleed is clipped.
    // Regression guard.
    // =========================================================================

    /**
     * A `<symbol>` with no `overflow` set clips its oversized child at the viewport
     * boundary. The probe pixel at canvas (32, 32) — inside the bleed region but
     * outside the 10×10 viewport — reads WHITE (background).
     *
     * `style.overflow == null` → `null != VISIBLE` → clip IS synthesized →
     * probe is white. Regression guard.
     *
     * Probe: (32, 32) — 2 px past the right/bottom edge of the symbol's viewport
     * (viewport right edge = 30, bottom edge = 30).
     * @covers SVG11.14.3.04
     */
    @Test
    fun `default overflow clips the oversized symbol child at the viewport boundary`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    // Symbol: 10×10 viewport, oversized red rect bleeds -5..15 in both axes.
                    symbol(id = "s", viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                        // x=-5, y=-5, w=20, h=20: bleeds 5 units outside the viewport on all sides.
                        rect(
                            x = -5f,
                            y = -5f,
                            width = 20f,
                            height = 20f,
                            style = Style(fill = Paint.Solid(color = TestColors.RED)),
                        )
                    }
                    // Use at (20,20), 10×10 — places the symbol viewport at canvas (20..30, 20..30).
                    use(href = "#s", x = 20f, y = 20f, width = 10f, height = 10f)
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Probe (32, 32): symbol space (12, 12) — outside the 10×10 viewport, inside the red bleed.
        // With clip (default): the clip rect (0..10 in symbol space) excludes (12,12) → WHITE background.
        // Without clip (overflow:visible): the bleed paints through → RED.
        // White == all channels near 1.0; absence of red bleed means red IS high (≈ white), not low.
        val probe = pixels[32, 32]
        assertTrue(
            actual = probe.red > 0.9f,
            message =
                "default overflow: probe (32,32) must be WHITE (clipped; red bleed doesn't reach this pixel); " +
                    "got red=${probe.red} green=${probe.green} blue=${probe.blue}",
        )
        assertTrue(
            actual = probe.green > 0.9f,
            message = "default overflow: probe (32,32) must be WHITE (all channels high); got green=${probe.green}",
        )
        assertTrue(
            actual = probe.blue > 0.9f,
            message = "default overflow: probe (32,32) must be WHITE (all channels high); got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T2: directly-constructed overflow=VISIBLE — symbol does NOT clip its viewport
    // VISIBLE is set directly in Style (bypasses the parser).
    //   VISIBLE == VISIBLE → gate is false → clip is NOT synthesized → bleed shows.
    // Regression guard for the gate + direct-construction path.
    // =========================================================================

    /**
     * A `<symbol>` with `style = Style(overflow = Overflow.VISIBLE)` (directly
     * constructed — no parser involved) does NOT clip its oversized child. The probe
     * pixel at canvas (32, 32) — inside the bleed region — reads RED.
     *
     * `style.overflow == Overflow.VISIBLE` → the gate
     * (`null != VISIBLE` for direct construction: `Overflow.VISIBLE != VISIBLE` is false)
     * means no clip is synthesized → red rect bleeds through → probe is RED.
     * Regression guard.
     *
     * Probe: (32, 32) — same pixel as T1, now RED because the clip is absent.
     */
    @Test
    fun `directly constructed overflow visible lets the symbol child paint beyond the viewport`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    symbol(
                        id = "s",
                        viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                        style = Style(overflow = Overflow.VISIBLE),
                    ) {
                        rect(
                            x = -5f,
                            y = -5f,
                            width = 20f,
                            height = 20f,
                            style = Style(fill = Paint.Solid(color = TestColors.RED)),
                        )
                    }
                    use(href = "#s", x = 20f, y = 20f, width = 10f, height = 10f)
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Probe (32, 32): overflow:visible → no clip → red rect bleeds through → RED.
        // The gate reads Style(overflow=VISIBLE) directly → no clip.
        val probe = pixels[32, 32]
        assertTrue(
            actual = probe.red > 0.9f,
            message =
                "overflow:visible (direct construction): probe (32,32) must be RED " +
                    "(bleed region is NOT clipped); got red=${probe.red} green=${probe.green} blue=${probe.blue}",
        )
        assertTrue(
            actual = probe.green < 0.1f,
            message =
                "overflow:visible (direct construction): probe (32,32) must have LOW green; " +
                    "got green=${probe.green}",
        )
        assertTrue(
            actual = probe.blue < 0.1f,
            message =
                "overflow:visible (direct construction): probe (32,32) must have LOW blue; " +
                    "got blue=${probe.blue}",
        )
    }

    // =========================================================================
    // T3: PARSED overflow="visible" — parse-driven probe
    // A parseSvgOverflow returning null would leave overflow null → clip fires →
    //   probe reads WHITE instead of RED.
    // =========================================================================

    /**
     * Parse an SVG string where the `<symbol>` carries `overflow="visible"` as a
     * bare presentation attribute, then rasterize. When [parseSvgOverflow] correctly
     * maps `"visible"` to [Overflow.VISIBLE], the gate is false → no clip → the
     * oversized red rect bleeds through → probe reads RED.
     *
     * Were [parseSvgOverflow] to return `null` instead, `style.overflow` would stay
     * null → `null != VISIBLE` → clip IS synthesized → the red bleed is clipped →
     * probe at (32, 32) would read WHITE instead of RED.
     *
     * ## Geometry
     * Same as T1/T2: canvas (32, 32) is in the bleed region (symbol space (12, 12)).
     * With correct parse: RED. With a null overflow: WHITE.
     */
    @Test
    fun `symbol parsed with overflow visible attribute lets the child paint beyond the viewport`() {
        // Use VektorRasterizer.rasterizeSvg(xml) — the parse-driven path — so parseSvgOverflow is
        // exercised. Directly building the doc (as in T2) would bypass the parser.
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    // Canvas 64×64 viewBox; symbol at (20,20) size 10×10; red bleed rect.
                    xml =
                        """<svg viewBox="0 0 64 64">""" +
                            """<symbol id="s" viewBox="0 0 10 10" overflow="visible">""" +
                            """<rect x="-5" y="-5" width="20" height="20" fill="red"/>""" +
                            """</symbol>""" +
                            """<use href="#s" x="20" y="20" width="10" height="10"/>""" +
                            """</svg>""",
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }
        val pixels = result.bitmap.toRasterPixelMap()

        // Probe (32, 32): in the red rect's bleed region, outside the 10×10 viewport.
        // overflow:visible (correctly parsed) → no clip → RED fill → low green, low blue.
        // A null overflow (clip fires → white background) would give green=1.0, blue=1.0.
        //
        // Discriminating channel: green.
        //   RED fill:  green ≈ 0    (< 0.1) → assertion passes.
        //   WHITE:     green = 1.0  (> 0.9) → assertion FAILS.
        val probe = pixels[32, 32]
        assertTrue(
            actual = probe.green < 0.1f,
            message =
                "overflow:visible (parsed): probe (32,32) must be RED (green < 0.1 = red fill; " +
                    "bleed region is NOT clipped when overflow=visible is correctly parsed); " +
                    "got red=${probe.red} green=${probe.green} blue=${probe.blue}. " +
                    "At scaffold parseSvgOverflow returns null → overflow stays null → " +
                    "clip IS synthesized → probe is WHITE (green=1.0 >> 0.1) → test FAILS.",
        )
        assertTrue(
            actual = probe.blue < 0.1f,
            message =
                "overflow:visible (parsed): probe (32,32) must have LOW blue (red fill, not white); " +
                    "got blue=${probe.blue}",
        )
    }
}
