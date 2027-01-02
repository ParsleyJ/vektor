package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `<text>`: glyph INK PRESENCE sampling
 * on a white background — never a reference comparison (font fallback
 * diverges per platform; the resvg-suite floors stay generous for the
 * same reason). 200×60 viewBox at 1:1 pixels.
 */
class TextRenderTest {
    @Test
    fun `text draws ink at the anchored baseline`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"Hxg" }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, size = RenderTestSupport.WIDE_CANVAS)
        assertTrue(actual = px.inkIn(x0 = 8, y0 = 16, x1 = 80, y1 = 42) > 20, message = "glyph ink above the baseline")
        assertEquals(
            expected = 0,
            actual = px.inkIn(x0 = 100, y0 = 0, x1 = 200, y1 = 60),
            message = "nothing right of the short string",
        )
        // y=40 is the BASELINE: the cap height sits above it, only
        // descenders (the g) below.
        val above = px.inkIn(x0 = 8, y0 = 16, x1 = 80, y1 = 40)
        val below = px.inkIn(x0 = 8, y0 = 41, x1 = 80, y1 = 60)
        assertTrue(actual = above > below * 2, message = "most ink above the baseline; got above=$above below=$below")
    }

    /** @covers SVG11.10.9.1.02 */
    @Test
    fun `text-anchor middle straddles the anchor x`() {
        val start =
            RenderTestSupport.rasterizeToPixels(
                doc = anchorDoc(anchor = TextAnchor.START),
                size = RenderTestSupport.WIDE_CANVAS,
            )
        assertEquals(
            expected = 0,
            actual = start.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60),
            message = "START: no ink left of the anchor",
        )
        assertTrue(
            actual = start.inkIn(x0 = 101, y0 = 0, x1 = 200, y1 = 60) > 20,
            message = "START: ink right of the anchor",
        )
        val middle =
            RenderTestSupport.rasterizeToPixels(
                doc = anchorDoc(anchor = TextAnchor.MIDDLE),
                size = RenderTestSupport.WIDE_CANVAS,
            )
        assertTrue(
            actual = middle.inkIn(x0 = 0, y0 = 0, x1 = 97, y1 = 60) > 10,
            message = "MIDDLE: ink left of the anchor",
        )
        assertTrue(
            actual = middle.inkIn(x0 = 103, y0 = 0, x1 = 200, y1 = 60) > 10,
            message = "MIDDLE: ink right of the anchor",
        )
        val end =
            RenderTestSupport.rasterizeToPixels(
                doc = anchorDoc(anchor = TextAnchor.END),
                size = RenderTestSupport.WIDE_CANVAS,
            )
        assertEquals(
            expected = 0,
            actual = end.inkIn(x0 = 103, y0 = 0, x1 = 200, y1 = 60),
            message = "END: no ink right of the anchor",
        )
        assertTrue(actual = end.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60) > 20, message = "END: ink left of the anchor")
    }

    @Test
    fun `tspan style change applies mid-text`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) {
                        +"aa"
                        tspan(style = Style(fill = Paint.Solid(color = TestColors.RED))) { +"bb" }
                    }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, size = RenderTestSupport.WIDE_CANVAS)
        val redInk =
            px.countWhere(x0 = 0, y0 = 0, x1 = 200, y1 = 60) { c ->
                c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f
            }
        val blackInk =
            px.countWhere(x0 = 0, y0 = 0, x1 = 200, y1 = 60) { c ->
                c.red < 0.3f && c.green < 0.3f && c.blue < 0.3f
            }
        assertTrue(actual = blackInk > 10, message = "the leading run paints black; got $blackInk")
        assertTrue(actual = redInk > 10, message = "the tspan paints red; got $redInk")
    }

    @Test
    fun `tspan pen controls shift the run`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 30f, style = Style(fontSize = 20f)) {
                        +"a"
                        tspan(x = 150f) { +"b" }
                    }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, size = RenderTestSupport.WIDE_CANVAS)
        assertTrue(actual = px.inkIn(x0 = 8, y0 = 0, x1 = 40, y1 = 60) > 5, message = "first run at the text origin")
        assertEquals(
            expected = 0,
            actual = px.inkIn(x0 = 60, y0 = 0, x1 = 145, y1 = 60),
            message = "gap between the runs is empty",
        )
        assertTrue(
            actual = px.inkIn(x0 = 148, y0 = 0, x1 = 190, y1 = 60) > 5,
            message = "the tspan restarts the pen at x=150",
        )
    }

    @Test
    fun `fill none text paints nothing`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f, fill = Paint.None)) { +"ghost" }
                }
            }
        assertEquals(
            expected = 0,
            actual =
                RenderTestSupport
                    .rasterizeToPixels(
                        doc = doc,
                        size = RenderTestSupport.WIDE_CANVAS,
                    ).inkIn(x0 = 0, y0 = 0, x1 = 200, y1 = 60),
        )
    }

    /**
     * Guard: LTR with START anchor places ink strictly to the right of the
     * anchor x.
     *
     * Constructed directly with [Style] so this guard is independent of
     * [parseSvgDirection].
     */
    @Test
    fun `direction ltr with start anchor puts ink to the right of the anchor x`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 100f,
                        y = 40f,
                        style = Style(fontSize = 24f, textAnchor = TextAnchor.START, direction = Direction.LTR),
                    ) { +"AB" }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, size = RenderTestSupport.WIDE_CANVAS)
        // Left zone [0, 99]: no ink — glyph flows rightward away from anchor.
        assertEquals(
            expected = 0,
            actual = px.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60),
            message =
                "direction=LTR + text-anchor=START: no ink must appear left of anchor x=100; " +
                    "got ${px.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60)} ink pixels in [0,99]",
        )
        // Right zone [101, 200]: ink present — glyphs sit to the right of anchor.
        assertTrue(
            actual = px.inkIn(x0 = 101, y0 = 0, x1 = 200, y1 = 60) > 0,
            message =
                "direction=LTR + text-anchor=START: ink must appear right of anchor x=100; " +
                    "got ${px.inkIn(x0 = 101, y0 = 0, x1 = 200, y1 = 60)} ink pixels in [101,200]",
        )
    }

    /**
     * RTL with START anchor places ink to the LEFT of the anchor x; the RIGHT
     * zone is empty because of the RTL layout flip.
     *
     * A [TextLayout] that ignored [Direction.RTL] would still render LTR (ink on
     * the right), breaking `inkIn(right zone) == 0`. This is the pixel evidence
     * that the layout flips for right-to-left text.
     *
     * Constructed directly with [Style] so the probe pins the TextLayout flip,
     * not [parseSvgDirection].
     * @covers SVG11.10.9.1.04
     */
    @Test
    fun `direction rtl with start anchor puts ink to the left of the anchor x`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                    text(
                        x = 100f,
                        y = 40f,
                        style = Style(fontSize = 24f, textAnchor = TextAnchor.START, direction = Direction.RTL),
                    ) { +"AB" }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, size = RenderTestSupport.WIDE_CANVAS)
        // Right zone [101, 200]: must be empty — RTL START anchor flows leftward.
        assertEquals(
            expected = 0,
            actual = px.inkIn(x0 = 101, y0 = 0, x1 = 200, y1 = 60),
            message =
                "direction=RTL + text-anchor=START: no ink must appear right of anchor x=100 " +
                    "(RTL text flows leftward from the anchor); " +
                    "got ${px.inkIn(x0 = 101, y0 = 0, x1 = 200, y1 = 60)} ink pixels in [101,200]",
        )
        // Left zone [0, 99]: ink present — glyphs cluster to the left of anchor.
        assertTrue(
            actual = px.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60) > 0,
            message =
                "direction=RTL + text-anchor=START: ink must appear left of anchor x=100; " +
                    "got ${px.inkIn(x0 = 0, y0 = 0, x1 = 99, y1 = 60)} ink pixels in [0,99]",
        )
    }

    /** Count pixels inside the box whose colour satisfies [predicate]. */
    private fun PixelMap.countWhere(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        predicate: (Color) -> Boolean,
    ): Int {
        var matches = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (predicate(this[x, y])) {
                    matches++
                }
            }
        }
        return matches
    }

    // =========================================================================
    // direction: RTL anchor-flip tests
    //
    // Canvas: 200×60 viewBox. Anchor x=100 (vertical midline).
    // Text: "AB" at fontSize=24, text-anchor=START.
    //
    // Zone layout:
    //   left zone  = x ∈  [0,  99]  — left  of anchor
    //   right zone = x ∈ [101, 200] — right of anchor
    //
    // LTR + START: glyph advances rightward from x=100 → ink falls in the
    //   right zone. LEFT zone must be empty. (Guard: direction-independent.)
    //
    // RTL + START: in RTL writing mode the "start" edge is on the RIGHT and
    //   the glyph cluster extends LEFTWARD from x=100 → ink falls in the left
    //   zone, right zone must be empty. A TextLayout that ignored direction
    //   would render the RTL run identically to LTR (ink on the right), breaking
    //   the `right zone == 0` assertion.
    // =========================================================================

    /** Count pixels darker than 0.5 luma inside the box. */
    private fun PixelMap.inkIn(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int =
        countWhere(x0 = x0, y0 = y0, x1 = x1, y1 = y1) { c ->
            0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f
        }

    private fun anchorDoc(anchor: TextAnchor): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f)) {
                text(
                    x = 100f,
                    y = 40f,
                    style = Style(fontSize = 24f, textAnchor = anchor),
                ) { +"mmmm" }
            }
        }
}
