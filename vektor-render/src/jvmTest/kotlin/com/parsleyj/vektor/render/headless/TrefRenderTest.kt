package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.rasterizeSvg
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `<tref>` rendering (TXT-13 #210).
 *
 * ## Canvas layout
 *
 * 200×60 viewBox at 1:1 pixels.  The `<text>` anchor is at x=20, y=40
 * (baseline) with fontSize=20.  The probe region for ink presence is
 * x∈[18, 90], y∈[20, 42] — wide enough to capture the "Text" glyphs
 * regardless of font-fallback advance widths, generous enough for
 * cross-platform font coverage, narrow enough to distinguish a zero-ink
 * failure.
 *
 * ## RED reason
 *
 * At scaffold:
 *  - The parser does not recognise `<tref>` (falls through to the
 *    unknown-element skip) → the `<text>` element has no runs.
 *  - [TextFlattening] Tref arm is a stub that emits nothing → even if a
 *    `Tref` run were produced, it would resolve to nothing.
 *
 * Both failures cause `inkIn(probe) == 0`, which makes the `> 0` and
 * `> threshold` assertions fail.
 *
 * ## Threshold guidance for the GREEN implementor
 *
 * `minInlineInk / 2` is the comparability floor — the tref variant
 * must lay down at least HALF the ink of the identical inline text.
 * An exact equality is deliberately NOT required because font-fallback
 * and subpixel rendering can vary; what matters is that glyphs are
 * PRESENT.  Adjust the denominator (e.g. to 3) if empirical runs show
 * tref ink consistently lower than 50% of inline ink.
 */
class TrefRenderTest {
    // -------------------------------------------------------------------------
    // R1 — tref renders the referenced text glyphs
    // -------------------------------------------------------------------------

    /**
     * `<text x=20 y=40><tref xlink:href="#t"/></text>` where `<text id="t">`
     * holds the string `"Text"` must produce measurable ink in the probe
     * region.
     *
     * RED: tref is not parsed → no runs → no glyphs → `inkIn(probe) == 0`
     * → the `> 0` assertion fails.
     *
     * Probe region (comments show the intent):
     *   x0=18, y0=20  — just left and above where "T" starts
     *   x1=90, y1=42  — covers cap height + a little below the baseline
     */
    @Test
    fun `tref renders the referenced text glyphs`() {
        // <defs> keeps the source <text> off the render canvas; only the
        // <text> with the <tref> should paint glyphs at (20, 40).
        val trefXml =
            """
            <svg xmlns="http://www.w3.org/2000/svg"
                 xmlns:xlink="http://www.w3.org/1999/xlink"
                 viewBox="0 0 200 60">
              <defs>
                <text id="t">Text</text>
              </defs>
              <text x="20" y="40" font-size="20">
                <tref xlink:href="#t"/>
              </text>
            </svg>
            """.trimIndent()
        val px =
            runBlocking {
                rasterizeSvg(
                    xml = trefXml,
                    size = CANVAS,
                    background = Color.White,
                )
            }.bitmap.toPixelMap()

        // Primary RED gate: at least one dark pixel in the probe region.
        val trefInk = px.inkIn(x0 = 18, y0 = 20, x1 = 90, y1 = 42)
        assertTrue(
            trefInk > 0,
            "tref must render glyphs; probe [18,20]→[90,42] inkIn=$trefInk (expected > 0)",
        )
    }

    // -------------------------------------------------------------------------
    // R2 — tref ink is comparable to inline text
    // -------------------------------------------------------------------------

    /**
     * Rendering `"Text"` via `<tref xlink:href="#t"/>` must produce comparable
     * ink to rendering the same string inline as `<text>Text</text>`.
     *
     * RED: tref renders nothing → `trefInk == 0` while `inlineInk > 0` →
     * the `trefInk >= inlineInk / 2` comparison fails.
     *
     * FLAG FOR GREEN: the `/2` floor is deliberately generous.  After GREEN,
     * confirm `inlineInk` empirically and tighten to `/3` only if the actual
     * values suggest it.
     */
    @Test
    fun `tref ink count is comparable to inline text rendering the same string`() {
        val inlineXml =
            """
            <svg xmlns="http://www.w3.org/2000/svg"
                 viewBox="0 0 200 60">
              <text x="20" y="40" font-size="20">Text</text>
            </svg>
            """.trimIndent()
        val trefXml =
            """
            <svg xmlns="http://www.w3.org/2000/svg"
                 xmlns:xlink="http://www.w3.org/1999/xlink"
                 viewBox="0 0 200 60">
              <defs>
                <text id="t">Text</text>
              </defs>
              <text x="20" y="40" font-size="20">
                <tref xlink:href="#t"/>
              </text>
            </svg>
            """.trimIndent()

        val inlinePx =
            runBlocking {
                rasterizeSvg(xml = inlineXml, size = CANVAS, background = Color.White)
            }.bitmap.toPixelMap()
        val trefPx =
            runBlocking {
                rasterizeSvg(xml = trefXml, size = CANVAS, background = Color.White)
            }.bitmap.toPixelMap()

        val inlineInk = inlinePx.inkIn(x0 = 18, y0 = 20, x1 = 90, y1 = 42)
        val trefInk = trefPx.inkIn(x0 = 18, y0 = 20, x1 = 90, y1 = 42)

        assertTrue(
            inlineInk > 0,
            "inline text guard: probe must have ink; got inlineInk=$inlineInk",
        )
        assertTrue(
            trefInk >= inlineInk / 2,
            "tref ink must be at least half the inline ink; " +
                "got trefInk=$trefInk vs inlineInk=$inlineInk",
        )
    }
}

// -------------------------------------------------------------------------
// File-level helpers — no local functions (per CLAUDE.md)
// -------------------------------------------------------------------------

/** 200×60 — matches [RenderTestSupport.WIDE_CANVAS]. */
private val CANVAS = IntSize(200, 60)

/**
 * Count pixels whose luminance is below 0.5 (dark = "ink") inside the
 * rectangle [x0, x1) × [y0, y1).  Mirrors [TextRenderTest.inkIn].
 */
private fun androidx.compose.ui.graphics.PixelMap.inkIn(
    x0: Int,
    y0: Int,
    x1: Int,
    y1: Int,
): Int {
    var count = 0
    for (y in y0 until y1) {
        for (x in x0 until x1) {
            val c = this[x, y]
            if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) count++
        }
    }
    return count
}
