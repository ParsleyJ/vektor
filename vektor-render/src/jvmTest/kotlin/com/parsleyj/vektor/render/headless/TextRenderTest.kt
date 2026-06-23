package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.core.text
import com.parsleyj.vektor.core.tspan
import com.parsleyj.vektor.core.unaryPlus
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pixel evidence for `<text>`: glyph INK PRESENCE sampling
 * on a white background — never a reference comparison (font fallback
 * diverges per platform; the resvg-suite floors stay generous for the
 * same reason). 200×60 viewBox at 1:1 pixels.
 */
class TextRenderTest {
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
                if (predicate(this[x, y])) matches++
            }
        }
        return matches
    }

    /** Count pixels darker than 0.5 luma inside the box. */
    private fun PixelMap.inkIn(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ): Int =
        countWhere(x0, y0, x1, y1) { c ->
            0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f
        }

    @Test
    fun `text draws ink at the anchored baseline`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) { +"Hxg" }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc, RenderTestSupport.WIDE_CANVAS)
        assertTrue(px.inkIn(8, 16, 80, 42) > 20, "glyph ink above the baseline")
        assertEquals(0, px.inkIn(100, 0, 200, 60), "nothing right of the short string")
        // y=40 is the BASELINE: the cap height sits above it, only
        // descenders (the g) below.
        val above = px.inkIn(8, 16, 80, 40)
        val below = px.inkIn(8, 41, 80, 60)
        assertTrue(above > below * 2, "most ink above the baseline; got above=$above below=$below")
    }

    private fun anchorDoc(anchor: TextAnchor): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 200f, 60f)) {
                text(
                    x = 100f,
                    y = 40f,
                    style = Style(fontSize = 24f, textAnchor = anchor),
                ) { +"mmmm" }
            }
        }

    @Test
    fun `text-anchor middle straddles the anchor x`() {
        val start = RenderTestSupport.rasterizeToPixels(anchorDoc(TextAnchor.START), RenderTestSupport.WIDE_CANVAS)
        assertEquals(0, start.inkIn(0, 0, 99, 60), "START: no ink left of the anchor")
        assertTrue(start.inkIn(101, 0, 200, 60) > 20, "START: ink right of the anchor")
        val middle = RenderTestSupport.rasterizeToPixels(anchorDoc(TextAnchor.MIDDLE), RenderTestSupport.WIDE_CANVAS)
        assertTrue(middle.inkIn(0, 0, 97, 60) > 10, "MIDDLE: ink left of the anchor")
        assertTrue(middle.inkIn(103, 0, 200, 60) > 10, "MIDDLE: ink right of the anchor")
        val end = RenderTestSupport.rasterizeToPixels(anchorDoc(TextAnchor.END), RenderTestSupport.WIDE_CANVAS)
        assertEquals(0, end.inkIn(103, 0, 200, 60), "END: no ink right of the anchor")
        assertTrue(end.inkIn(0, 0, 99, 60) > 20, "END: ink left of the anchor")
    }

    @Test
    fun `tspan style change applies mid-text`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f)) {
                        +"aa"
                        tspan(style = Style(fill = Paint.Solid(TestColors.RED))) { +"bb" }
                    }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc, RenderTestSupport.WIDE_CANVAS)
        val redInk =
            px.countWhere(0, 0, 200, 60) { c ->
                c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f
            }
        val blackInk =
            px.countWhere(0, 0, 200, 60) { c ->
                c.red < 0.3f && c.green < 0.3f && c.blue < 0.3f
            }
        assertTrue(blackInk > 10, "the leading run paints black; got $blackInk")
        assertTrue(redInk > 10, "the tspan paints red; got $redInk")
    }

    @Test
    fun `tspan pen controls shift the run`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 60f)) {
                    text(x = 10f, y = 30f, style = Style(fontSize = 20f)) {
                        +"a"
                        tspan(x = 150f) { +"b" }
                    }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc, RenderTestSupport.WIDE_CANVAS)
        assertTrue(px.inkIn(8, 0, 40, 60) > 5, "first run at the text origin")
        assertEquals(0, px.inkIn(60, 0, 145, 60), "gap between the runs is empty")
        assertTrue(px.inkIn(148, 0, 190, 60) > 5, "the tspan restarts the pen at x=150")
    }

    @Test
    fun `fill none text paints nothing`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 60f)) {
                    text(x = 10f, y = 40f, style = Style(fontSize = 24f, fill = Paint.None)) { +"ghost" }
                }
            }
        assertEquals(0, RenderTestSupport.rasterizeToPixels(doc, RenderTestSupport.WIDE_CANVAS).inkIn(0, 0, 200, 60))
    }
}
