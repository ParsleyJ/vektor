package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.writeSvg
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Values of text properties that give other pixels than the initial value, on the text of [svg]. */
private val STYLES: List<String> =
    listOf(
        "dominant-baseline: hanging",
        "dominant-baseline: text-after-edge",
        "letter-spacing: 3",
        "word-spacing: 6",
        "text-decoration: underline line-through",
        "writing-mode: tb",
        "direction: rtl",
        "direction: rtl; unicode-bidi: bidi-override",
        "transform-origin: 30px 40px",
    )

/** Values of text properties that act on a part of a text. */
private val SPAN_STYLES: List<String> = listOf("baseline-shift: super", "baseline-shift: -25%", "alignment-baseline: middle")

/** Text that `writeSvg` wrote must give the same pixels after reading it again (ADR-0027). */
class WrittenTextRenderTest {
    @Test
    fun `text keeps its pixels after writing and reading`() {
        for (style in STYLES) {
            checkPixels(svg(text = style))
            checkPixels(svg(group = style))
        }
        for (style in SPAN_STYLES) {
            checkPixels(svg(span = style))
        }
    }

    private fun checkPixels(xml: String) {
        val pixels = pixels(xml)
        assertFalse(pixels.contentEquals(pixels(svg())), "no effect: $xml")
        val written = runBlocking { writeSvg(VektorParser.parse(xml).doc) }
        assertEquals(emptyList(), written.issues, xml)
        assertContentEquals(pixels, pixels(written.svg), written.svg)
    }
}

private fun svg(
    group: String = "",
    text: String = "",
    span: String = "",
): String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 60"><rect width="200" height="60" fill="#ccddee"/>
        <g style="$group" transform="scale(1.1)"><text x="60" y="35" font-size="20" fill="#3366cc" stroke="#aa0000" stroke-width="2"
            transform="rotate(5)" style="$text">Ab, cd <tspan style="$span">ef</tspan></text></g></svg>"""

private fun pixels(xml: String): IntArray {
    val map: PixelMap =
        RenderTestSupport.rasterizeToPixels(runBlocking { VektorParser.parse(xml).doc }, RenderTestSupport.WIDE_CANVAS)
    return map.buffer
}
