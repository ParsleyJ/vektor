package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `baseline-shift` rendering.
 *
 * All tests rasterize a 200×100 viewport at 1:1 pixels with black text
 * (`fontSize = 24f`, baseline at `y = 50`). The tall viewport gives room
 * for the glyph to shift both up and down without clipping.
 *
 * **Strategy — vertical DIRECTION, not magnitude.**
 * We assert WHICH ROW the ink appears on (centroid or topmost inked row),
 * not the exact pixel offset. This survives font-metric variation across
 * Skiko versions while still discriminating: an implementation that applied
 * no shift would produce the same row for shifted and unshifted renders.
 *
 * The probe: [topInkedRow] in a vertical strip centred on the glyph
 * (rows covering the full glyph band, x restricted to the first glyph).
 * A HIGHER value = LOWER on screen (SVG Y grows downward).
 * So:
 * - `super`/positive shift → topInkedRow of shifted render is SMALLER than
 *   unshifted (ink moved up = lower row index).
 * - `sub`/negative shift → topInkedRow of shifted render is LARGER.
 * - Horizontal advance is unchanged: inkedExtent in x across the full
 *   line is the same between shifted and unshifted renders.
 */
class BaselineShiftRenderTest {
    /** @covers SVG11.10.9.2.03 */
    @Test
    fun `super baseline-shift moves ink above the baseline compared to unshifted`() {
        // Both texts: single "O" at x=10, y=50, fontSize=24.
        // Unshifted: O sits on the baseline row band.
        // Shifted (super): O is raised — its topmost ink row is smaller.
        val canvas = RenderTestSupport.WIDE_CANVAS
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 10
        val scanY1 = 90

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val superDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                doc = baselineDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )
        val pxSuper =
            RenderTestSupport.rasterizeToPixels(
                doc = superDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )

        val baseTop = pxBase.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)
        val superTop = pxSuper.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)

        assertTrue(
            actual = superTop < baseTop,
            message =
                "super baseline-shift must raise the glyph: superTop ($superTop) must be " +
                    "strictly less than baseTop ($baseTop)",
        )
    }

    @Test
    fun `positive Length baseline-shift moves ink above the baseline compared to unshifted`() {
        // Length(12f) — half the fontSize, a clear visible shift at 24px.
        val canvas = RenderTestSupport.WIDE_CANVAS
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 10
        val scanY1 = 90

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val raisedDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Length(userUnits = 12f))) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                doc = baselineDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )
        val pxRaised =
            RenderTestSupport.rasterizeToPixels(
                doc = raisedDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )

        val baseTop = pxBase.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)
        val raisedTop = pxRaised.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)

        assertTrue(
            actual = raisedTop < baseTop,
            message =
                "Length(12f) baseline-shift must raise the glyph: raisedTop ($raisedTop) must be " +
                    "strictly less than baseTop ($baseTop)",
        )
    }

    // =========================================================================
    // super shifts ink UP (smaller y index)
    // =========================================================================

    @Test
    fun `sub baseline-shift moves ink below the baseline compared to unshifted`() {
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 10
        val scanY1 = 90

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val subDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Sub)) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                doc = baselineDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )
        val pxSub =
            RenderTestSupport.rasterizeToPixels(
                doc = subDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )

        val baseTop = pxBase.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)
        val subTop = pxSub.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)

        assertTrue(
            actual = subTop > baseTop,
            message =
                "sub baseline-shift must lower the glyph: subTop ($subTop) must be " +
                    "strictly greater than baseTop ($baseTop)",
        )
    }

    // =========================================================================
    // positive Length shifts ink UP
    // =========================================================================

    @Test
    fun `doubly-nested super sits higher than singly-nested super`() {
        // Single super: tspan(super) { "O" } → shift = +S.
        // Double super: tspan(super) { tspan(super) { "O" } } → shift = +S +S = +2S.
        // The doubly-nested glyph must have a smaller topInkedRow (higher on canvas).
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 5
        val scanY1 = 95

        val singleSuperDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 16f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                    }
                }
            }
        val doubleSuperDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 16f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) {
                            tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                        }
                    }
                }
            }

        val pxSingle =
            RenderTestSupport.rasterizeToPixels(
                doc = singleSuperDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )
        val pxDouble =
            RenderTestSupport.rasterizeToPixels(
                doc = doubleSuperDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )

        val singleTop = pxSingle.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)
        val doubleTop = pxDouble.topInkedRow(x0 = glyphX0, y0 = scanY0, x1 = glyphX1, y1 = scanY1)

        assertTrue(
            actual = doubleTop < singleTop,
            message =
                "doubly-nested super must sit higher than singly-nested super: " +
                    "doubleTop ($doubleTop) must be strictly less than singleTop ($singleTop)",
        )
    }

    // =========================================================================
    // sub / negative Length shifts ink DOWN
    // =========================================================================

    @Test
    fun `baseline-shift does not change horizontal inked extent of the run`() {
        // The shift changes the Y placement of the glyph but must NOT affect
        // how far the pen advances horizontally (no horizontal displacement).
        // We compare the inked x-extent of a multi-glyph run with and without shift.
        //
        // It is a regression LOCK confirming x-invariance, not a RED test: it is
        // included here as documentation of the contract.
        val y0 = 5
        val y1 = 95
        val x0 = 5
        val x1 = 195

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"Hello" }
                }
            }
        val shiftedDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Length(userUnits = 12f))) { +"Hello" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                doc = baselineDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )
        val pxShifted =
            RenderTestSupport.rasterizeToPixels(
                doc = shiftedDoc,
                size =
                    androidx.compose.ui.unit
                        .IntSize(width = 200, height = 100),
            )

        val extentBase = pxBase.inkedExtent(x0 = x0, y0 = y0, x1 = x1, y1 = y1)
        val extentShifted = pxShifted.inkedExtent(x0 = x0, y0 = y0, x1 = x1, y1 = y1)

        // Allow a 1-pixel rounding tolerance on the extent comparison.
        assertTrue(
            actual = kotlin.math.abs(n = extentShifted - extentBase) <= 1,
            message =
                "baseline-shift must not alter horizontal advance: " +
                    "extentBase=$extentBase extentShifted=$extentShifted (tolerance ±1px)",
        )
    }

    // =========================================================================
    // Cumulative: doubly-nested super sits HIGHER than singly-nested super
    // =========================================================================

    /**
     * The topmost (minimum y-index) row in the column band [x0..x1) × [y0..y1)
     * that contains at least one dark pixel. Returns [y1] (off the bottom)
     * if no ink is found — a safe sentinel that makes "unshifted == shifted"
     * comparisons produce equality, which the inequality assertions catch.
     */
    private fun PixelMap.topInkedRow(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int {
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val c = this[x, y]
                if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) {
                    return y
                }
            }
        }
        return y1 // no ink found — sentinel
    }

    // =========================================================================
    // Horizontal advance is unchanged: shift affects Y only
    // =========================================================================

    /**
     * Horizontal inked extent (rightmost inked x − leftmost inked x) in
     * [x0..x1) × [y0..y1). Used to verify horizontal advance is unaffected
     * by baseline-shift.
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
