package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.Style
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `baseline-shift` rendering (TXT-4).
 *
 * All tests rasterize a 200×100 viewport at 1:1 pixels with black text
 * (`fontSize = 24f`, baseline at `y = 50`). The tall viewport gives room
 * for the glyph to shift both up and down without clipping.
 *
 * **Strategy — vertical DIRECTION, not magnitude.**
 * We assert WHICH ROW the ink appears on (centroid or topmost inked row),
 * not the exact pixel offset. This survives font-metric variation across
 * Skiko versions while still failing at stub (no shift applied → row
 * identical for shifted and unshifted renders).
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
 *
 * **RED at stub:** TextFlattening returns baselineShift=0f for every run;
 * PenAccumulator.place does not apply the shift. Both shifted and unshifted
 * renders produce identical bitmaps, so direction assertions fail.
 */
class BaselineShiftRenderTest {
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
                if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) return y
            }
        }
        return y1 // no ink found — sentinel
    }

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
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    break
                }
            }
        }
        return if (maxX < minX) 0 else maxX - minX
    }

    // =========================================================================
    // super shifts ink UP (smaller y index)
    // =========================================================================

    /** @covers SVG11.10.9.2.03 */
    @Test
    fun `super baseline-shift moves ink above the baseline compared to unshifted`() {
        // Both texts: single "O" at x=10, y=50, fontSize=24.
        // Unshifted: O sits on the baseline row band.
        // Shifted (super): O is raised — its topmost ink row is smaller.
        //
        // At stub (no shift): both renders are identical → topRows equal →
        // assertion "superTop < baseTop" fails.
        val canvas = RenderTestSupport.WIDE_CANVAS
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 10
        val scanY1 = 90

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val superDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                baselineDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )
        val pxSuper =
            RenderTestSupport.rasterizeToPixels(
                superDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )

        val baseTop = pxBase.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)
        val superTop = pxSuper.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)

        assertTrue(
            superTop < baseTop,
            "super baseline-shift must raise the glyph: superTop ($superTop) must be " +
                "strictly less than baseTop ($baseTop)",
        )
    }

    // =========================================================================
    // positive Length shifts ink UP
    // =========================================================================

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
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val raisedDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Length(12f))) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                baselineDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )
        val pxRaised =
            RenderTestSupport.rasterizeToPixels(
                raisedDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )

        val baseTop = pxBase.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)
        val raisedTop = pxRaised.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)

        assertTrue(
            raisedTop < baseTop,
            "Length(12f) baseline-shift must raise the glyph: raisedTop ($raisedTop) must be " +
                "strictly less than baseTop ($baseTop)",
        )
    }

    // =========================================================================
    // sub / negative Length shifts ink DOWN
    // =========================================================================

    @Test
    fun `sub baseline-shift moves ink below the baseline compared to unshifted`() {
        // At stub (no shift): renders identical → tops equal → assertion fails.
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 10
        val scanY1 = 90

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"O" }
                }
            }
        val subDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Sub)) { +"O" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                baselineDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )
        val pxSub =
            RenderTestSupport.rasterizeToPixels(
                subDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )

        val baseTop = pxBase.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)
        val subTop = pxSub.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)

        assertTrue(
            subTop > baseTop,
            "sub baseline-shift must lower the glyph: subTop ($subTop) must be " +
                "strictly greater than baseTop ($baseTop)",
        )
    }

    // =========================================================================
    // Cumulative: doubly-nested super sits HIGHER than singly-nested super
    // =========================================================================

    @Test
    fun `doubly-nested super sits higher than singly-nested super`() {
        // Single super: tspan(super) { "O" } → shift = +S.
        // Double super: tspan(super) { tspan(super) { "O" } } → shift = +S +S = +2S.
        // The doubly-nested glyph must have a smaller topInkedRow (higher on canvas).
        //
        // At stub: both renders are unshifted → tops equal → assertion fails.
        val glyphX0 = 8
        val glyphX1 = 40
        val scanY0 = 5
        val scanY1 = 95

        val singleSuperDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 16f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                    }
                }
            }
        val doubleSuperDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 16f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Super)) {
                            tspan(style = Style(baselineShift = BaselineShift.Super)) { +"O" }
                        }
                    }
                }
            }

        val pxSingle =
            RenderTestSupport.rasterizeToPixels(
                singleSuperDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )
        val pxDouble =
            RenderTestSupport.rasterizeToPixels(
                doubleSuperDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )

        val singleTop = pxSingle.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)
        val doubleTop = pxDouble.topInkedRow(glyphX0, scanY0, glyphX1, scanY1)

        assertTrue(
            doubleTop < singleTop,
            "doubly-nested super must sit higher than singly-nested super: " +
                "doubleTop ($doubleTop) must be strictly less than singleTop ($singleTop)",
        )
    }

    // =========================================================================
    // Horizontal advance is unchanged: shift affects Y only
    // =========================================================================

    @Test
    fun `baseline-shift does not change horizontal inked extent of the run`() {
        // The shift changes the Y placement of the glyph but must NOT affect
        // how far the pen advances horizontally (no horizontal displacement).
        // We compare the inked x-extent of a multi-glyph run with and without shift.
        //
        // At stub: both renders are identical → extents equal → this test PASSES at stub
        // (it is a regression LOCK confirming x-invariance, not a RED test).
        // It is included here as documentation of the contract; it turns into a
        // genuine regression guard once the GREEN implementation is in place.
        //
        // NOTE: This test is GREEN-AT-STUB (both renders are unshifted at scaffold).
        // It is labeled here for clarity; it will remain GREEN after GREEN phase too.
        val y0 = 5
        val y1 = 95
        val x0 = 5
        val x1 = 195

        val baselineDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) { +"Hello" }
                }
            }
        val shiftedDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    text(x = 10f, y = 50f, style = Style(fontSize = 24f)) {
                        tspan(style = Style(baselineShift = BaselineShift.Length(12f))) { +"Hello" }
                    }
                }
            }

        val pxBase =
            RenderTestSupport.rasterizeToPixels(
                baselineDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )
        val pxShifted =
            RenderTestSupport.rasterizeToPixels(
                shiftedDoc,
                androidx.compose.ui.unit
                    .IntSize(200, 100),
            )

        val extentBase = pxBase.inkedExtent(x0, y0, x1, y1)
        val extentShifted = pxShifted.inkedExtent(x0, y0, x1, y1)

        // Allow a 1-pixel rounding tolerance on the extent comparison.
        assertTrue(
            kotlin.math.abs(extentShifted - extentBase) <= 1,
            "baseline-shift must not alter horizontal advance: " +
                "extentBase=$extentBase extentShifted=$extentShifted (tolerance ±1px)",
        )
    }
}
