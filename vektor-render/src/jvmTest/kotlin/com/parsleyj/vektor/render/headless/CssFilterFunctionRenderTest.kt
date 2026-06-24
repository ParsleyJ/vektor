package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.rasterizeSvg
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for CSS `filter` shorthand function rendering (FLT-8 #206).
 *
 * All documents are SVG markup strings fed through [rasterizeSvg] so the test
 * exercises the full parse→project→render pipeline. The stub in
 * [parseCssFilterFunctions] returns `null` for any inline filter-function list,
 * meaning the filter property is unset after parse. A rect with a CSS filter
 * function will render as an unfiltered rect.
 *
 * **Why tests are RED:** because the stub leaves the filter unset:
 * - `grayscale filter desaturates a coloured fill` — green fill stays green
 *   (no desaturation), so the channel-spread assertion fails.
 * - `blur filter softens a hard edge` — red fill stays sharp, so the pixel
 *   just outside the edge is pure white (green channel = 1.0 > threshold 0.9).
 * - `invert filter flips a dark fill toward light` — blue fill stays blue,
 *   so red channel stays near 0 instead of near 1.
 * - `drop-shadow filter renders an offset copy` — no shadow ink placed, so the
 *   pixel in the expected shadow core is white instead of dark.
 *
 * The 64×64 canvas, white background, and coarse thresholds mirror
 * [FilterRenderTest] / [FeColorMatrixRenderTest]. Thresholds are wide
 * enough to flip from RED to GREEN without adjustment once GREEN lands.
 */
class CssFilterFunctionRenderTest {
    // ---- grayscale desaturates a green fill ---------------------------------

    /**
     * A mid-green rect (`fill: green` = `#008000` ≈ `(0, 0.502, 0, 1)`) with
     * `filter: grayscale(1)`.
     *
     * After correct desaturation the luma weight of pure mid-green is:
     *   0.2126×0 + 0.7152×0.502 + 0.0722×0 ≈ 0.359 → R≈G≈B≈0.359 (grey).
     * The channel spread (max - min) must be very small (< 0.1).
     *
     * **RED now:** stub → filter unset → green rect stays green →
     * G≈0.502, R≈0, B≈0 → spread ≈ 0.502 > 0.1 → FAILS.
     */
    @Test
    fun `grayscale filter desaturates a coloured fill`() {
        val px =
            rasterizeSvgToPixels(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
               <rect x="16" y="16" width="32" height="32"
                     style="fill: green; filter: grayscale(1)"/>
            </svg>""",
            )
        val centre = px[32, 32]
        val maxCh = maxOf(centre.red, centre.green, centre.blue)
        val minCh = minOf(centre.red, centre.green, centre.blue)
        assertTrue(
            maxCh - minCh < 0.1f,
            "grayscale filter: centre must be near-grey (R≈G≈B); " +
                "got R=${centre.red} G=${centre.green} B=${centre.blue}, spread=${maxCh - minCh}",
        )
    }

    // ---- blur softens a hard edge --------------------------------------------

    /**
     * A red rect (x=16..48, y=16..48) with `filter: blur(3px)`.
     *
     * The right edge is at x=48. A pixel 2px outside (x=50) is pure white
     * without a filter. With blur, red bleeds outside, dropping green/blue below 1.
     *
     * **RED now:** stub → filter unset → no blur → px[50,32] is pure white
     * (green=1.0 ≥ 0.9) → FAILS on green < 0.9.
     */
    @Test
    fun `blur filter softens a hard edge`() {
        val px =
            rasterizeSvgToPixels(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
               <rect x="16" y="16" width="32" height="32"
                     style="fill: red; filter: blur(3px)"/>
            </svg>""",
            )
        // Edge at x=48; px[50,32] is 2px outside.
        assertTrue(
            px[50, 32].green < 0.9f,
            "blur filter: green must drop below white 2px outside the edge; " +
                "got green=${px[50, 32].green} (stub → unset → no blur → white stays white)",
        )
        assertTrue(
            px[50, 32].blue < 0.9f,
            "blur filter: blue must drop below white 2px outside the edge; " +
                "got blue=${px[50, 32].blue}",
        )
    }

    // ---- invert flips a dark fill toward light -------------------------------

    /**
     * A pure-blue rect (`fill: blue`) with `filter: invert(1)`.
     *
     * invert(1) = Table([1, 0]) for R/G/B → pure blue input (R=0, G=0, B=1)
     * maps to yellow output (R=1, G=1, B=0).
     *
     * **RED now:** stub → filter unset → blue stays blue → R≈0 → FAILS on red > 0.7.
     */
    @Test
    fun `invert filter flips a dark fill toward light`() {
        val px =
            rasterizeSvgToPixels(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
               <rect x="16" y="16" width="32" height="32"
                     style="fill: blue; filter: invert(1)"/>
            </svg>""",
            )
        val centre = px[32, 32]
        assertTrue(
            centre.red > 0.7f,
            "invert(1) of blue: red must be high (yellow output); " +
                "got red=${centre.red} at $centre (stub → filter unset → blue unchanged)",
        )
        assertTrue(
            centre.green > 0.7f,
            "invert(1) of blue: green must be high (yellow output); " +
                "got green=${centre.green} at $centre",
        )
    }

    // ---- drop-shadow renders an offset copy ---------------------------------

    /**
     * A red rect (x=12, y=12, w=20, h=20) with `filter: drop-shadow(8px 8px 2px black)`.
     *
     * Shadow offset +(8,8) → shadow core [20,40]×[20,40]. px[36,36] is inside
     * the shadow core but outside the source rect [12,32]×[12,32] → pure shadow.
     *
     * **RED now:** stub → filter unset → no shadow → px[36,36] is white →
     * luminance ≈ 1 → FAILS on luminance < 0.5.
     */
    @Test
    fun `drop-shadow filter renders an offset copy`() {
        val px =
            rasterizeSvgToPixels(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
               <rect x="12" y="12" width="20" height="20"
                     style="fill: red; filter: drop-shadow(8px 8px 2px black)"/>
            </svg>""",
            )
        val shadow = px[36, 36]
        val luminance = 0.2126f * shadow.red + 0.7152f * shadow.green + 0.0722f * shadow.blue
        assertTrue(
            luminance < 0.5f,
            "drop-shadow filter: pixel inside shadow core must be dark; " +
                "luminance=$luminance at $shadow (stub → filter unset → no shadow → white here)",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helper (no local functions)
// ---------------------------------------------------------------------------

/**
 * Parse and rasterize [svgMarkup] at 64×64 over a white background, returning the [PixelMap].
 */
private fun rasterizeSvgToPixels(svgMarkup: String): PixelMap =
    runBlocking {
        rasterizeSvg(
            xml = svgMarkup,
            size = IntSize(64, 64),
            background = Color.White,
        )
    }.bitmap.toPixelMap()
