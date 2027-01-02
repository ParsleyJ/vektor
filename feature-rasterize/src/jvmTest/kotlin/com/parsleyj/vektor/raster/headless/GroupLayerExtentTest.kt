package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A group layer (`isolation`, `opacity`) is as large as the box of its content: nothing drawn may be outside it. */
class GroupLayerExtentTest {
    @Test
    fun `a group layer cuts nothing off`() {
        val cut =
            CONTENTS.filter { entry ->
                val plain = draw(content = entry.value)
                assertTrue(
                    actual =
                        plain.any { pixel ->
                            pixel != Color.White
                        },
                    message = "${entry.key} draws something",
                )
                plain != draw(content = """<g style="isolation:isolate">${entry.value}</g>""")
            }
        assertEquals(expected = emptySet(), actual = cut.keys)
    }

    private fun draw(content: String): List<Color> {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">$content</svg>"""
        return runBlocking {
            val drawing =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = SIDE, height = SIDE),
                    background = ArgbColor.WHITE,
                )
            val pixels = drawing.bitmap.toRasterPixelMap()
            List(size = SIDE * SIDE) { index -> pixels[index % SIDE, index / SIDE] }
        }
    }
}

private const val SIDE = 128

private val CONTENTS =
    mapOf(
        "lines by y" to
            """<text x="4" y="8" font-size="8"><tspan x="4" y="8">One</tspan><tspan x="4" y="40">Two</tspan><tspan x="4" y="90">Three</tspan></text>""",
        "lines by dy" to
            """<text x="4" y="8" font-size="8">One<tspan x="4" dy="26">Two</tspan><tspan x="4" dy="60">Three</tspan></text>""",
        "columns by x" to """<text x="4" y="8" font-size="8">A<tspan x="50">B</tspan><tspan x="110">C</tspan></text>""",
        "lists of x and y" to """<text x="4 60 110" y="8 60 110" font-size="8">ABC</text>""",
        "a path far from the start" to
            """<path id="p" d="M70 120H126" fill="none"/><text font-size="8"><textPath href="#p">Hello</textPath></text>""",
        "vertical" to """<text x="64" y="4" font-size="8" writing-mode="tb">Downwards</text>""",
        "letter-spacing" to """<text x="4" y="8" font-size="8" letter-spacing="50">ABC</text>""",
        "word-spacing" to """<text x="4" y="8" font-size="8" word-spacing="90">A B</text>""",
        "textLength" to """<text x="4" y="8" font-size="8" textLength="110">ABC</text>""",
        "textLength on two pieces of a line" to
            """<text x="4" y="8" font-size="8" rotate="0"><tspan textLength="60">AB</tspan><tspan textLength="55">CD</tspan></text>""",
        "rotate" to """<text x="100" y="60" font-size="60" rotate="180">MW</text>""",
        "rotate at the end" to """<text x="127" y="64" font-size="40" rotate="180" text-anchor="end">M</text>""",
        "rotate and textLength" to
            """<text x="40" y="12" font-size="16" rotate="90" textLength="130" lengthAdjust="spacingAndGlyphs">M</text>""",
        "a wide letter between narrow ones, turned and stretched" to
            """<text x="64" y="120" font-size="8" rotate="-90" textLength="100" lengthAdjust="spacingAndGlyphs">Wiiiii</text>""",
        "vertical with negative letter-spacing from right to left" to
            """<text x="100" y="60" font-size="8" writing-mode="tb" direction="rtl" letter-spacing="-40">H</text>""",
        "vertical with negative letter-spacing from right to left, turned" to
            """<text x="60" y="80" font-size="8" writing-mode="tb" direction="rtl" letter-spacing="-40" rotate="-90">H</text>""",
        "stretched letters" to
            """<text x="4" y="60" font-size="8" font-style="italic" textLength="100" lengthAdjust="spacingAndGlyphs">f</text>""",
        "negative letter-spacing" to """<text x="120" y="36" font-size="12" letter-spacing="-28">IIIII</text>""",
        "negative word-spacing" to """<text x="120" y="36" font-size="12" word-spacing="-60">I I I</text>""",
        "negative letter-spacing at the end" to
            """<text x="120" y="36" font-size="12" letter-spacing="-28" text-anchor="end">IIIII</text>""",
        "negative letter-spacing from right to left" to
            """<text x="4" y="36" font-size="12" letter-spacing="-28" direction="rtl">IIIII</text>""",
        "text-anchor end" to """<text x="124" y="60" font-size="16" text-anchor="end">WWWWWWW</text>""",
        "text-anchor end over two lines" to
            """<text x="124" y="20" font-size="8" text-anchor="end">One<tspan y="60">Two and three</tspan></text>""",
        "right to left" to """<text x="124" y="60" font-size="16" direction="rtl">WWWWWWW</text>""",
        "vertical with rotate and spacing" to
            """<text x="64" y="20" font-size="16" writing-mode="tb" rotate="90" letter-spacing="20">WWW</text>""",
        "vertical at the end" to
            """<text x="64" y="124" font-size="16" writing-mode="tb" text-anchor="end">WWWWWWW</text>""",
        "vertical along a path" to
            """<path id="q" d="M0 0H1" fill="none"/><text x="100" y="40" font-size="16" writing-mode="tb"><textPath href="#q">WWW</textPath></text>""",
        "a path and dy" to
            """<path id="r" d="M4 10H120" fill="none"/><text font-size="8"><textPath href="#r">A<tspan dy="60">B</tspan><tspan dy="40">C</tspan></textPath></text>""",
        "text after a path" to
            """<path id="s" d="M4 10H120" fill="none"/><text font-size="8"><textPath href="#s"><tspan dy="90">A</tspan></textPath>After</text>""",
        "one line far outside" to
            """<text x="4" y="8" font-size="8">One<tspan x="3e38">Far</tspan><tspan x="-3e38">Far</tspan><tspan x="4" y="40">Two</tspan></text>""",
        "shapes far outside" to
            """<rect x="4" y="4" width="8" height="8"/><rect x="3e38" width="9" height="9"/><rect x="-3e38" width="9" height="9"/>""",
        "shapes far outside and enlarged" to
            """<g transform="scale(4)"><rect x="4" y="4" width="8" height="8"/><rect x="3e38" width="9" height="9"/><rect x="-3e38" width="9" height="9"/></g>""",
        "baseline-shift" to """<text x="4" y="120" font-size="8">A<tspan baseline-shift="90">B</tspan></text>""",
    )
