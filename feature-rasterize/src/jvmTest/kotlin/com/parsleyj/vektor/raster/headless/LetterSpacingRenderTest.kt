package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `letter-spacing` rendering.
 *
 * All tests rasterize a 200×60 viewport at 1:1 pixels with black text
 * (`fontSize = 24f`, baseline at `y = 40`).
 *
 * **Strategy — direction, not magnitude.**
 * The SVG spec allows trailing-spacing gaps at the end of each run (a
 * known limitation), so the absolute pixel position of glyphs may shift. We
 * assert the DIRECTION of the change, not pixel-exact offsets:
 *
 * - Positive spacing → ink spans a WIDER horizontal extent than zero spacing.
 * - Two-run text: run 2 starts further right with positive spacing on run 1.
 * - Negative spacing → ink spans a NARROWER extent than zero spacing.
 *
 * The probe is the inked EXTENT (rightmost inked x − leftmost inked x) in the
 * glyph band (rows 15..50, which covers ascenders to descenders for 24px at
 * y=40). Extent — NOT inked-column count: letter-spacing inserts WHITESPACE
 * between glyphs, which grows the horizontal extent but leaves the count of
 * inked columns roughly constant (and for wide glyphs, non-monotonic as
 * overlapping diagonals uncrowd). Extent is the metric that tracks spacing.
 */
class LetterSpacingRenderTest {
    /** @covers SVG11.10.11.01 */
    @Test
    fun `positive letter-spacing yields a strictly wider inked extent than zero spacing`() {
        // "IIIII" — five thin glyphs. At letterSpacing=0 the glyphs are
        // narrow and tightly packed. At letterSpacing=20 each glyph is
        // followed by 20 additional user units, spreading the run across
        // more columns.
        //
        // Probe: inked extent in the glyph row band x=8..195, y=15..50.
        val glyphY0 = 15
        val glyphY1 = 50
        val x0 = 8
        val x1 = 195

        val zeroSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, letterSpacing = 0f),
                    ) { +"IIIII" }
                }
            }
        val wideSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, letterSpacing = 20f),
                    ) { +"IIIII" }
                }
            }

        val extentZero =
            RenderTestSupport
                .rasterizeToPixels(doc = zeroSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkedExtent(x0 = x0, y0 = glyphY0, x1 = x1, y1 = glyphY1)
        val extentSpaced =
            RenderTestSupport
                .rasterizeToPixels(doc = wideSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkedExtent(x0 = x0, y0 = glyphY0, x1 = x1, y1 = glyphY1)

        assertTrue(
            actual = extentSpaced > extentZero,
            message =
                "letter-spacing=20 must produce a strictly wider inked extent than letter-spacing=0; " +
                    "extentZero=$extentZero extentSpaced=$extentSpaced in y=$glyphY0..$glyphY1",
        )
    }

    // =========================================================================
    // Advance widens: positive letter-spacing spreads glyphs further apart
    // =========================================================================

    @Test
    fun `run 2 ends further right when run 1 has positive letter-spacing`() {
        // Two tspans: "AA" (run 1 with spacing) then "BB" (run 2 without own spacing).
        // With letterSpacing=20 on run 1, the pen after run 1 advances further, so
        // run 2 ("BB", the last content on the line) is placed further right and
        // its right edge — the rightmost ink on the whole line — moves right.
        //
        // We measure the whole-line RIGHTMOST inked column rather than the
        // leftmost-ink in a right zone: run 1's own glyphs spread under spacing
        // and would leak into any fixed right zone, confounding a "where does
        // BB start" probe. The line's right edge is unambiguous — it can only
        // grow if run 2 was actually pushed right by run 1's advance.
        val glyphY0 = 15
        val glyphY1 = 50
        val x0 = 8
        val x1 = 195

        val zeroSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(letterSpacing = 0f)) { +"AA" }
                        tspan(style = Style()) { +"BB" }
                    }
                }
            }
        val wideSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(letterSpacing = 20f)) { +"AA" }
                        tspan(style = Style()) { +"BB" }
                    }
                }
            }

        val pxZero = RenderTestSupport.rasterizeToPixels(doc = zeroSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)
        val pxSpaced = RenderTestSupport.rasterizeToPixels(doc = wideSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)

        // Whole-line rightmost inked column for each render.
        val rightmostZero = findRightmostInkedColumn(px = pxZero, x0 = x0, x1 = x1, y0 = glyphY0, y1 = glyphY1)
        val rightmostSpaced = findRightmostInkedColumn(px = pxSpaced, x0 = x0, x1 = x1, y0 = glyphY0, y1 = glyphY1)

        assertTrue(
            actual = rightmostSpaced > rightmostZero,
            message =
                "run 2 ('BB') must end further right when run 1 has letter-spacing=20; " +
                    "rightmostZero=$rightmostZero rightmostSpaced=$rightmostSpaced in x=$x0..$x1",
        )
    }

    // =========================================================================
    // Pen advances between runs: run 2 starts further right with positive spacing
    // =========================================================================

    @Test
    fun `negative letter-spacing yields a strictly narrower inked extent than zero spacing`() {
        // "MMMMM" — wide glyphs. At letterSpacing=-3 the inter-glyph gap shrinks;
        // the total inked column span is smaller than at spacing=0.
        //
        // -3 is conservative enough that glyphs don't fully collapse on each
        // other for 24px text; the assertion is direction-only.
        val glyphY0 = 15
        val glyphY1 = 50
        val x0 = 8
        val x1 = 195

        val zeroSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, letterSpacing = 0f),
                    ) { +"MMMMM" }
                }
            }
        val negSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, letterSpacing = -3f),
                    ) { +"MMMMM" }
                }
            }

        val extentZero =
            RenderTestSupport
                .rasterizeToPixels(doc = zeroSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkedExtent(x0 = x0, y0 = glyphY0, x1 = x1, y1 = glyphY1)
        val extentNeg =
            RenderTestSupport
                .rasterizeToPixels(doc = negSpacingDoc, size = RenderTestSupport.WIDE_CANVAS)
                .inkedExtent(x0 = x0, y0 = glyphY0, x1 = x1, y1 = glyphY1)

        assertTrue(
            actual = extentNeg < extentZero,
            message =
                "letter-spacing=-3 must produce a strictly narrower inked extent than letter-spacing=0; " +
                    "extentZero=$extentZero extentNeg=$extentNeg in y=$glyphY0..$glyphY1",
        )
    }

    // =========================================================================
    // Negative narrows: negative letter-spacing compresses the glyph extent
    // =========================================================================

    /**
     * Horizontal inked EXTENT (rightmost inked x − leftmost inked x) in
     * [x0..x1) × [y0..y1); `0` if the region has no ink. This captures how
     * far the glyph run spreads — the quantity letter-spacing actually
     * changes — whereas an inked-column COUNT stays roughly constant under
     * spacing (the gaps it inserts are whitespace, not ink).
     */
    private fun PixelMap.inkedExtent(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int {
        var minX = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        for (x in x0 until x1) {
            for (y in y0 until y1) {
                val c = this[x, y]
                if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) {
                    if (x < minX) {
                        minX = x
                    }
                    if (x > maxX) {
                        maxX = x
                    }
                    break
                }
            }
        }
        return if (maxX < minX) {
            0
        } else {
            maxX - minX
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /**
     * Return the x-index of the rightmost column in [x0..x1) × [y0..y1) that
     * contains at least one dark pixel, or [x0] if no ink is found.
     */
    private fun findRightmostInkedColumn(
        px: PixelMap,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int,
    ): Int {
        for (x in x1 - 1 downTo x0) {
            for (y in y0 until y1) {
                val c = px[x, y]
                if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) {
                    return x
                }
            }
        }
        return x0
    }
}
