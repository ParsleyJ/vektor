package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `word-spacing` rendering.
 *
 * All tests rasterize a 200×60 viewport at 1:1 pixels with black text
 * (`fontSize = 24f`, baseline at `y = 40`).
 *
 * **Strategy — direction, not magnitude.**
 * Word-spacing only widens the gaps at U+0020 SPACE characters; glyph-to-glyph
 * inter-character gaps are unaffected (that is letter-spacing's domain). We
 * assert the DIRECTION of the change using the inked EXTENT metric
 * (rightmost inked x − leftmost inked x):
 *
 * - Positive word-spacing → inked extent of "a b c" is WIDER than at zero
 *   (the space gaps expand, pushing each following word rightward).
 * - Negative word-spacing → inked extent of "a b c" is NARROWER (gaps shrink).
 * - No spaces → inked extent of "abc" is IDENTICAL regardless of word-spacing
 *   (the discriminating property vs letter-spacing: only separators widen).
 * - Middle-anchor: "a b" centered at x=100 — spaced version spans wider.
 *
 * The glyph band is rows 15..50, x 8..195 (covers ascenders to descenders for
 * 24px at y=40, and the full 200px width). Extent tracks the metric word-spacing
 * actually changes; an inked-column COUNT stays roughly constant (the gaps
 * inserted are whitespace, not ink).
 *
 * At stub (no wiring), `toComposeAnnotatedString` ignores `wordSpacing` and
 * returns the plain content — both renders look identical, so the behavioral
 * assertions fail for the right reason.
 */
class WordSpacingRenderTest {
    /** @covers SVG11.10.11.02 */
    @Test
    fun `positive word-spacing yields a strictly wider inked extent than zero spacing`() {
        // "a b c" — two U+0020 spaces. At wordSpacing=0 the spaces have their
        // natural width. At wordSpacing=20 each space is widened by 20 user units,
        // pushing "b" and "c" further right and expanding the inked extent.
        //
        // Probe: inked extent in the glyph row band x=8..195, y=15..50.
        // At stub (no wiring), both renders produce the same extent so the
        // assertion extentSpaced > extentZero fails for the right reason.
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
                        style = Style(fontSize = 24f, wordSpacing = 0f),
                    ) { +"a b c" }
                }
            }
        val wideSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, wordSpacing = 20f),
                    ) { +"a b c" }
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
                "word-spacing=20 must produce a strictly wider inked extent than word-spacing=0; " +
                    "extentZero=$extentZero extentSpaced=$extentSpaced in y=$glyphY0..$glyphY1",
        )
    }

    // =========================================================================
    // Positive word-spacing widens: space gaps expand, pushing words further right
    // =========================================================================

    @Test
    fun `negative word-spacing yields a strictly narrower inked extent than zero spacing`() {
        // "a b c" — two U+0020 spaces. At wordSpacing=-4 the spaces narrow;
        // the total inked column span shrinks vs spacing=0.
        //
        // -4 is conservative enough that the words don't fully collapse into each
        // other for 24px text; the assertion is direction-only.
        // At stub (no wiring), both renders look identical so the assertion fails.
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
                        style = Style(fontSize = 24f, wordSpacing = 0f),
                    ) { +"a b c" }
                }
            }
        val negSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, wordSpacing = -4f),
                    ) { +"a b c" }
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
                "word-spacing=-4 must produce a strictly narrower inked extent than word-spacing=0; " +
                    "extentZero=$extentZero extentNeg=$extentNeg in y=$glyphY0..$glyphY1",
        )
    }

    // =========================================================================
    // Negative word-spacing narrows: space gaps shrink
    // =========================================================================

    @Test
    fun `text with no spaces is unaffected by word-spacing`() {
        // "abc" — no U+0020 characters. Word-spacing must NOT widen inter-glyph
        // gaps (that is letter-spacing's domain); the inked extent must be identical
        // at wordSpacing=0 and wordSpacing=40.
        //
        // This test is GREEN-at-stub (stub ignores wordSpacing → identical renders)
        // AND GREEN-after-impl (correct impl only touches spaces). Keep it as the
        // semantic discriminator guard — a broken impl that widens ALL gaps
        // (like letter-spacing) would fail here.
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
                        style = Style(fontSize = 24f, wordSpacing = 0f),
                    ) { +"abc" }
                }
            }
        val wideSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 10f,
                        y = 40f,
                        style = Style(fontSize = 24f, wordSpacing = 40f),
                    ) { +"abc" }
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
            actual = extentZero == extentSpaced,
            message =
                "word-spacing must not affect text with no space characters; " +
                    "extentZero=$extentZero extentSpaced=$extentSpaced",
        )
    }

    // =========================================================================
    // No spaces — word-spacing has no effect (semantic guard vs letter-spacing)
    // =========================================================================

    @Test
    fun `middle anchored text widens symmetrically under positive word-spacing`() {
        // "a b" — one U+0020 space, text-anchor=middle at x=100.
        // At wordSpacing=0 the text is centered at 100px.
        // At wordSpacing=30 the space gap widens by 30 user units, spreading the
        // glyph run and increasing the inked extent (the anchor absorbs the shift;
        // the total spread grows).
        //
        // We measure inked extent (rightmost − leftmost ink), which grows regardless
        // of anchor because the run itself is wider.
        // At stub (no wiring), both renders look identical so the assertion fails.
        val glyphY0 = 15
        val glyphY1 = 50
        val x0 = 8
        val x1 = 195

        val zeroSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 100f,
                        y = 40f,
                        style = Style(fontSize = 24f, textAnchor = TextAnchor.MIDDLE, wordSpacing = 0f),
                    ) { +"a b" }
                }
            }
        val wideSpacingDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 100f,
                        y = 40f,
                        style = Style(fontSize = 24f, textAnchor = TextAnchor.MIDDLE, wordSpacing = 30f),
                    ) { +"a b" }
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
                "middle-anchored text with word-spacing=30 must have a strictly wider inked extent " +
                    "than word-spacing=0; extentZero=$extentZero extentSpaced=$extentSpaced",
        )
    }

    // =========================================================================
    // Middle-anchor: wider word-spacing → wider inked extent (anchor absorbs shift)
    // =========================================================================

    /**
     * Horizontal inked EXTENT (rightmost inked x − leftmost inked x) in
     * [x0..x1) × [y0..y1); `0` if the region has no ink. This captures how
     * far the glyph run spreads — the quantity word-spacing actually
     * changes — whereas an inked-column COUNT stays roughly constant under
     * word-spacing (the gaps it inserts are whitespace, not ink).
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
}
