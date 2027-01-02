package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `text-decoration` rendering.
 *
 * All tests rasterize a 200×60 viewport at 1:1 pixels with black text
 * (`fontSize = 24f`, baseline at `y = 40`). The lines are declared on the text
 * itself and so are black too: any unexpected ink in the probe region is a
 * decoration-line pixel.
 *
 * The probe strategy targets narrow horizontal bands where the spec says
 * the decoration line sits, not where glyph ink normally lands:
 *
 * - Underline: pixels AT OR BELOW the baseline (y >= 40). Without
 *   decoration there are only descender pixels here; with underline there
 *   must be a solid horizontal stripe. The band starts ON the baseline row
 *   and is deliberately DEEP (y=40..55): underline offset and thickness
 *   are font metrics, and the Linux default font paints a 1-px stripe
 *   exactly on y=40 (per-row ink profile from validation runs:
 *   y=39:16 y=40:67 y=41..:0), which a strictly-below band can never see.
 *   The fixtures have no descenders, so depth costs nothing, and the
 *   relative threshold absorbs any glyph anti-alias spill into y=40.
 * - Line-through: pixels at mid-glyph-height (y ≈ 24–35). Without
 *   decoration the strip is sparse glyph ink; with line-through there must
 *   be a solid stripe.
 * - Overline: pixels above the capitals, where the line's ascent is.
 *   Without decoration there is zero ink; with overline there must be ink.
 *
 * Because font metrics diverge per platform, all thresholds are conservative
 * (ink > small positive value), not tight.
 */
class TextDecorationRenderTest {
    @Test
    fun `underlined text has ink below the baseline that is absent without decoration`() {
        // Reference: same text with NO decoration must have zero (or near-zero)
        // solid ink at or below the baseline ("Mmm" at size 24 has no
        // descenders). Then with underline=true that band must have ink. The
        // band spans y=40..55 because the underline's offset below the
        // baseline is a font metric that varies per platform — on Linux it
        // is zero, so the stripe sits on the baseline row itself.
        val belowBaselineY0 = 40
        val belowBaselineY1 = 55
        val x0 = 8
        val x1 = 100

        val noDecoDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"Mmm" }
                }
            }
        val underlineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style =
                            Style(
                                fontSize = 24f,
                                textDecoration =
                                    TextDecoration(
                                        underline = true,
                                        overline = false,
                                        lineThrough = false,
                                    ),
                            ),
                    ) { +"Mmm" }
                }
            }

        val noDecoPx = RenderTestSupport.rasterizeToPixels(doc = noDecoDoc, size = RenderTestSupport.WIDE_CANVAS)
        val underlinePx = RenderTestSupport.rasterizeToPixels(doc = underlineDoc, size = RenderTestSupport.WIDE_CANVAS)
        val noDecoInk = noDecoPx.inkIn(x0 = x0, y0 = belowBaselineY0, x1 = x1, y1 = belowBaselineY1)
        val underlineInk = underlinePx.inkIn(x0 = x0, y0 = belowBaselineY0, x1 = x1, y1 = belowBaselineY1)

        assertTrue(
            actual = underlineInk > noDecoInk + 10,
            message =
                "underlined text must have significantly more ink below the baseline than undecorated text; " +
                    "undecorated=$noDecoInk underlined=$underlineInk in y=$belowBaselineY0..$belowBaselineY1\n" +
                    "noDeco rows:     ${noDecoPx.rowProfile(x0 = x0, y0 = 36, x1 = x1, y1 = 59)}\n" +
                    "underlined rows: ${underlinePx.rowProfile(x0 = x0, y0 = 36, x1 = x1, y1 = 59)}",
        )
    }

    @Test
    fun `line-through text has a solid horizontal stripe through the glyph mid-height`() {
        // "MMMM" — wide, all-cap, minimal descender noise. The line-through
        // stripe sits at roughly half the cap height above the baseline,
        // approximately y = 28..34 for fontSize=24, baseline=40.
        // Without decoration this band contains some glyph ink but no horizontal
        // stripe; with line-through there must be a clearly denser row.
        // We verify by counting ink in the narrow probe band and asserting it
        // substantially exceeds the no-decoration count (the stripe fills pixels
        // the glyphs do not reach between letter gaps).
        val stripeY0 = 28
        val stripeY1 = 36
        val x0 = 8
        val x1 = 120

        val noDecoDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"MMMM" }
                }
            }
        val lineThroughDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style =
                            Style(
                                fontSize = 24f,
                                textDecoration =
                                    TextDecoration(
                                        underline = false,
                                        overline = false,
                                        lineThrough = true,
                                    ),
                            ),
                    ) { +"MMMM" }
                }
            }

        val noDecoInk =
            RenderTestSupport
                .rasterizeToPixels(doc = noDecoDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkIn(x0 = x0, y0 = stripeY0, x1 = x1, y1 = stripeY1)
        val lineThroughInk =
            RenderTestSupport
                .rasterizeToPixels(doc = lineThroughDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkIn(x0 = x0, y0 = stripeY0, x1 = x1, y1 = stripeY1)

        assertTrue(
            actual = lineThroughInk > noDecoInk + 10,
            message =
                "line-through text must have significantly more horizontal ink at mid-glyph than undecorated; " +
                    "undecorated=$noDecoInk lineThrough=$lineThroughInk in y=$stripeY0..$stripeY1",
        )
    }

    // =========================================================================
    // Underline: ink below the baseline
    // =========================================================================

    @Test
    fun `overlined text has ink above the glyph ascender that is absent without decoration`() {
        // "Mmm" at fontSize=24, baseline=40: the capitals reach roughly y≈23, and the
        // overline sits on the line's ascent, at y≈14..18 depending on the font.
        val aboveGlyphY0 = 12
        val aboveGlyphY1 = 20
        val x0 = 8
        val x1 = 100

        val noDecoDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"Mmm" }
                }
            }
        val overlineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style =
                            Style(
                                fontSize = 24f,
                                textDecoration =
                                    TextDecoration(
                                        underline = false,
                                        overline = true,
                                        lineThrough = false,
                                    ),
                            ),
                    ) { +"Mmm" }
                }
            }

        val noDecoInk =
            RenderTestSupport
                .rasterizeToPixels(doc = noDecoDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkIn(x0 = x0, y0 = aboveGlyphY0, x1 = x1, y1 = aboveGlyphY1)
        val overlineInk =
            RenderTestSupport
                .rasterizeToPixels(doc = overlineDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkIn(x0 = x0, y0 = aboveGlyphY0, x1 = x1, y1 = aboveGlyphY1)

        assertTrue(
            actual = noDecoInk == 0,
            message =
                "without overline there must be zero ink above the ascender band " +
                    "(y=$aboveGlyphY0..$aboveGlyphY1); got noDecoInk=$noDecoInk",
        )
        assertTrue(
            actual = overlineInk > 5,
            message =
                "overlined text must have ink above the ascender (y=$aboveGlyphY0..$aboveGlyphY1); " +
                    "got $overlineInk",
        )
    }

    // =========================================================================
    // Line-through: ink across the mid-glyph horizontal band
    // =========================================================================

    @Test
    fun `underline and line-through together paint both stripes`() {
        // A run with both underline=true and lineThrough=true must show ink in
        // BOTH probe bands. Both assertions compare against the same text
        // undecorated — like the single-decoration tests — so antialiasing
        // spill just below the baseline can neither fake nor mask a stripe.
        // The underline band spans y=40..55 for the same platform-metric
        // reason as the underline test.
        val underlineY0 = 40
        val underlineY1 = 55
        val lineThroughY0 = 28
        val lineThroughY1 = 36
        val x0 = 8
        val x1 = 120

        val noDecoDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"MMMM" }
                }
            }
        val combinedDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style =
                            Style(
                                fontSize = 24f,
                                textDecoration =
                                    TextDecoration(
                                        underline = true,
                                        overline = false,
                                        lineThrough = true,
                                    ),
                            ),
                    ) { +"MMMM" }
                }
            }

        val noDecoPx = RenderTestSupport.rasterizeToPixels(doc = noDecoDoc, size = RenderTestSupport.WIDE_CANVAS)
        val px = RenderTestSupport.rasterizeToPixels(doc = combinedDoc, size = RenderTestSupport.WIDE_CANVAS)
        val noDecoBelowInk = noDecoPx.inkIn(x0 = x0, y0 = underlineY0, x1 = x1, y1 = underlineY1)
        val noDecoMidInk = noDecoPx.inkIn(x0 = x0, y0 = lineThroughY0, x1 = x1, y1 = lineThroughY1)
        val belowInk = px.inkIn(x0 = x0, y0 = underlineY0, x1 = x1, y1 = underlineY1)
        val midInk = px.inkIn(x0 = x0, y0 = lineThroughY0, x1 = x1, y1 = lineThroughY1)

        assertTrue(
            actual = belowInk > noDecoBelowInk + 10,
            message =
                "combined underline+lineThrough must have significantly more ink below the baseline " +
                    "(underline band) than undecorated text; undecorated=$noDecoBelowInk " +
                    "combined=$belowInk in y=$underlineY0..$underlineY1\n" +
                    "noDeco rows:   ${noDecoPx.rowProfile(x0 = x0, y0 = 36, x1 = x1, y1 = 59)}\n" +
                    "combined rows: ${px.rowProfile(x0 = x0, y0 = 36, x1 = x1, y1 = 59)}",
        )
        assertTrue(
            actual = midInk > noDecoMidInk + 10,
            message =
                "combined underline+lineThrough must have significantly more ink at mid-glyph " +
                    "(line-through band) than undecorated text; undecorated=$noDecoMidInk " +
                    "combined=$midInk in y=$lineThroughY0..$lineThroughY1",
        )
    }

    // =========================================================================
    // Overline: ink above the ascender
    // =========================================================================

    @Test
    fun `the overline of small text is as thin as its font size asks`() {
        val large = """<text x="40" y="100" font-size="40" text-decoration="overline">...</text>"""
        val small = """<g transform="scale(20)"><text x="2" y="5" font-size="2" text-decoration="overline">...</text></g>"""

        assertEquals(expected = 0, actual = RenderTestSupport.differingPixels(first = large, second = small))
    }

    @Test
    fun `the lines have the colour of their text`() {
        val decorated = """text-decoration="underline overline line-through" font-size="40">Same words</text>"""
        val pixels =
            RenderTestSupport.pixelsOf(
                content = """<text x="20" y="60" fill="#ff0000" $decorated<text x="20" y="140" fill="#00ff00" $decorated""",
            )
        val dark =
            (0 until pixels.height).sumOf { y ->
                (0 until pixels.width).count { x -> pixels[x, y].red + pixels[x, y].green < DARK }
            }

        assertEquals(expected = 0, actual = dark)
    }

    /** Count pixels in [x0..x1) × [y0..y1) darker than 0.5 luma. */
    private fun PixelMap.inkIn(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int {
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val c = this[x, y]
                if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) {
                    count++
                }
            }
        }
        return count
    }

    // =========================================================================
    // Combined underline + line-through
    // =========================================================================

    /**
     * Per-row ink counts in [x0..x1) for y in [y0..y1), formatted
     * `y=NN:count …` — embedded in failure messages so a red run on a
     * platform with different font metrics shows exactly which rows the
     * decoration inks instead of just a band total.
     */
    private fun PixelMap.rowProfile(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): String =
        (y0 until y1).joinToString(separator = " ") { y -> "y=$y:${inkIn(x0 = x0, y0 = y, x1 = x1, y1 = y + 1)}" }
}

/** A pixel of pure red, of pure green or of the background is lighter in the two channels together. */
private const val DARK: Float = 0.9f
