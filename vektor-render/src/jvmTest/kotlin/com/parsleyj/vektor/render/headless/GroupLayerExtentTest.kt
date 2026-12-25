package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A group layer (`isolation`, `opacity`) is as large as the box of its content: nothing drawn may be outside it. */
class GroupLayerExtentTest {
    @Test
    fun `a group layer cuts nothing off`() {
        for (entry in CONTENTS) {
            val plain = draw(entry.value)
            assertTrue(plain.any { pixel -> pixel != Color.White }, "${entry.key} draws something")
            assertEquals(plain, draw("""<g style="isolation:isolate">${entry.value}</g>"""), entry.key)
        }
    }

    private fun draw(content: String): List<Color> {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">$content</svg>"""
        return runBlocking {
            val drawing = VektorRasterizer.rasterize(VektorParser.parse(svg).doc, IntSize(SIDE, SIDE), background = Color.White)
            val pixels = drawing.bitmap.toPixelMap()
            List(SIDE * SIDE) { index -> pixels[index % SIDE, index / SIDE] }
        }
    }
}

private const val SIDE = 128

private val CONTENTS =
    mapOf(
        "lines by y" to
            """<text x="4" y="8" font-size="8"><tspan x="4" y="8">One</tspan><tspan x="4" y="40">Two</tspan><tspan x="4" y="90">Three</tspan></text>""",
        "lines by dy" to """<text x="4" y="8" font-size="8">One<tspan x="4" dy="26">Two</tspan><tspan x="4" dy="60">Three</tspan></text>""",
        "columns by x" to """<text x="4" y="8" font-size="8">A<tspan x="50">B</tspan><tspan x="110">C</tspan></text>""",
        "lists of x and y" to """<text x="4 60 110" y="8 60 110" font-size="8">ABC</text>""",
        "a path far from the start" to
            """<path id="p" d="M70 120H126" fill="none"/><text font-size="8"><textPath href="#p">Hello</textPath></text>""",
        "vertical" to """<text x="64" y="4" font-size="8" writing-mode="tb">Downwards</text>""",
        "letter-spacing" to """<text x="4" y="8" font-size="8" letter-spacing="50">ABC</text>""",
        "word-spacing" to """<text x="4" y="8" font-size="8" word-spacing="90">A B</text>""",
        "textLength" to """<text x="4" y="8" font-size="8" textLength="110">ABC</text>""",
        "one line far outside" to
            """<text x="4" y="8" font-size="8">One<tspan x="3e38">Far</tspan><tspan x="-3e38">Far</tspan><tspan x="4" y="40">Two</tspan></text>""",
        "shapes far outside" to
            """<rect x="4" y="4" width="8" height="8"/><rect x="3e38" width="9" height="9"/><rect x="-3e38" width="9" height="9"/>""",
        "shapes far outside and enlarged" to
            """<g transform="scale(4)"><rect x="4" y="4" width="8" height="8"/><rect x="3e38" width="9" height="9"/><rect x="-3e38" width="9" height="9"/></g>""",
        "baseline-shift" to """<text x="4" y="120" font-size="8">A<tspan baseline-shift="90">B</tspan></text>""",
    )
