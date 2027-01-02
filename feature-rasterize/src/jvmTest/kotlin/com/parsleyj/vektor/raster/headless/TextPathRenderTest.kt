package com.parsleyj.vektor.raster.headless

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pixel evidence for text on a path. A straight horizontal path must draw a text as the same text
 * without the path, and a path with a `transform` as the same path written in the coordinates of
 * the text. The font is monospaced: it has no kerning, which text on a path leaves out.
 */
class TextPathRenderTest {
    @Test
    fun `bounding box clip contains rotated spaced glyph`() {
        val defs =
            """<defs><path id="p" d="M200 100H210"/>""" +
                """<clipPath id="c" clipPathUnits="objectBoundingBox"><rect width="1" height="1"/></clipPath></defs>"""
        val text =
            """<text font-family="monospace" font-size="20" letter-spacing="200" rotate="90">""" +
                """<textPath href="#p" startOffset="-100">F</textPath></text>"""
        val pixels = RenderTestSupport.pixelsOf(content = defs + text)
        assertEquals(expected = 0, actual = pixels.inkIn(x0 = 0, y0 = 0, x1 = pixels.width, y1 = pixels.height))
        val visible = text.replace(oldValue = """startOffset="-100"""", newValue = """startOffset="0"""")
        assertEquals(
            expected = 0,
            actual =
                RenderTestSupport.differingPixels(
                    first = defs + visible,
                    second =
                        defs + """<g clip-path="url(#c)">$visible</g>""",
                ),
        )
    }

    /** @covers SVG11.10.4.04 */
    @Test
    fun `rotation on a path turns around the glyph start`() {
        val straight = """<text font-family="monospace" font-size="40" x="100" y="100" rotate="90">F</text>"""
        val onPath =
            """<defs><path id="p" d="M100 100H300"/></defs><text font-family="monospace" font-size="40" rotate="90"><textPath href="#p">F</textPath></text>"""
        assertEquals(expected = 0, actual = RenderTestSupport.differingPixels(first = straight, second = onPath))
    }

    /** @covers SVG11.10.5.03 */
    @Test
    fun `rotation lists repeat and nested spans override inherited values`() {
        for (content in listOf("ABCD", """AB<tspan rotate="90">CD</tspan>EF""")) {
            val attributes = """font-family="monospace" font-size="30" rotate="0 90 180""""
            val straight = """<text $attributes x="100" y="100">$content</text>"""
            val onPath = """<defs><path id="p" d="M100 100H350"/></defs><text $attributes><textPath href="#p">$content</textPath></text>"""
            assertEquals(
                expected = 0,
                actual = RenderTestSupport.differingPixels(first = straight, second = onPath),
                message = content,
            )
        }
    }

    @Test
    fun `zero rotation leaves path rendering unchanged`() {
        val path = """<defs><path id="p" d="M50 120 A100 100 0 0 1 250 120"/></defs>"""
        val text = """<text font-family="monospace" font-size="30" ROTATION><textPath href="#p">ABCD</textPath></text>"""
        assertEquals(
            expected = 0,
            actual =
                RenderTestSupport.differingPixels(
                    first = path + text.replace(oldValue = "ROTATION", newValue = ""),
                    second = path + text.replace(oldValue = "ROTATION", newValue = """rotate="0""""),
                ),
        )
    }

    @Test
    fun `rotated path glyph bounding box maps gradient like straight text`() {
        val gradient =
            """<defs><linearGradient id="g"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient>""" +
                """<path id="p" d="M100 100H300"/></defs>"""
        val attributes = """font-family="monospace" font-size="40" fill="url(#g)" rotate="90""""
        val straight = """<text $attributes x="100" y="100">F</text>"""
        val onPath = """<text $attributes><textPath href="#p">F</textPath></text>"""
        assertEquals(
            expected = 0,
            actual =
                RenderTestSupport.differingPixels(
                    first = gradient + straight,
                    second =
                        gradient + onPath,
                ),
        )
    }

    /** @covers SVG11.10.5.02, SVG11.10.11.02, SVG11.10.13.3.02 */
    @Test
    fun `text on a straight path looks as it does without the path`() {
        val different =
            STRAIGHT_TEXTS.filter { case ->
                val attributes = "font-family=\"monospace\" font-size=\"20\" y=\"100\" ${case.key}"
                val onPath = "<text $attributes><textPath xlink:href=\"#line\">${case.value}</textPath></text>"
                RenderTestSupport.differingPixels(
                    first = "<text $attributes>${case.value}</text>",
                    second =
                        LINE + onPath,
                ) !=
                    0
            }

        assertEquals(expected = emptyMap(), actual = different)
    }

    /** @covers SVG11.10.13.2.01, SVG11.10.13.2.06 */
    @Test
    fun `a path with a transform carries text as the path written out`() {
        val different =
            TRANSFORMED_PATHS.filter { case ->
                RenderTestSupport.differingPixels(
                    first = onPath(attributes = case.value),
                    second = onPath(attributes = case.key),
                ) !=
                    0
            }

        assertEquals(expected = emptyMap(), actual = different)
    }

    private fun onPath(attributes: String): String =
        """
        <defs><path id="p" $attributes/></defs>
        <text font-family="monospace" font-size="20" text-anchor="middle"><textPath xlink:href="#p" startOffset="50%">Fgh jkl</textPath></text>
        """.trimIndent()
}

private const val LINE: String = "<defs><path id=\"line\" d=\"M0 100H400\"/></defs>"

/** The attributes of a `<text>` and its content. */
private val STRAIGHT_TEXTS: Map<String, String> =
    mapOf(
        "" to "Ab<tspan fill=\"red\">cd</tspan>ef",
        "x=\"20\"" to "Ab<tspan dx=\"30\" dy=\"-20\">cd</tspan>ef",
        "x=\"40\" dx=\"15\" dy=\"30\"" to "Abc",
        "x=\"30 90\" dx=\"5 10 15\" dy=\"-10 -20 50\"" to "Abcde",
        "x=\"10\" rotate=\"0\"" to "A<tspan dx=\"10 20\" dy=\"10 20\">bcd</tspan>ef",
        "x=\"10\" word-spacing=\"40\"" to "Ab cd ef",
        "x=\"390\" word-spacing=\"40\" text-anchor=\"end\"" to "Ab cd ef",
        "x=\"200\" text-anchor=\"middle\" dx=\"30\"" to "Ab<tspan dx=\"50\">cd</tspan>",
        "x=\"100\" text-anchor=\"middle\"" to "Abc<tspan dy=\"20\">d</tspan><tspan x=\"300\">ef</tspan>gh",
        "letter-spacing=\"10\"" to "Ab <tspan>cd</tspan>",
    )

/** The attributes of a path with a `transform`, and of the same path without one. */
private val TRANSFORMED_PATHS: Map<String, String> =
    mapOf(
        "d=\"M0 0H180\" transform=\"translate(200 10) rotate(90)\"" to "d=\"M200 10V190\"",
        "d=\"M10 40H190\" transform=\"scale(2)\"" to "d=\"M20 80H380\"",
        "d=\"M10 40Q60 0 110 80T190 40\" transform=\"scale(2)\"" to "d=\"M20 80Q120 0 220 160T380 80\"",
        "d=\"M0 40L100 100H200\" transform=\"skewX(45)\"" to "d=\"M40 40L200 100H300\"",
        "d=\"M0 90C50 0 100 0 200 90\" transform=\"skewX(45)\"" to "d=\"M90 90C50 0 100 0 290 90\"",
        "d=\"M20 0A80 80 0 0 1 180 0\" transform=\"translate(200 0) rotate(90)\"" to "d=\"M200 20A80 80 0 0 1 200 180\"",
        "d=\"M50 150A75 100 0 0 1 200 150\" transform=\"scale(2 1)\"" to "d=\"M100 150A150 100 0 0 1 400 150\"",
        "d=\"M-350 150A150 100 0 0 1 -50 150\" transform=\"scale(-1 1)\"" to "d=\"M350 150A150 100 0 0 0 50 150\"",
        "d=\"M50 20H350V180Z\" transform=\"translate(0 200) scale(1 -1)\"" to "d=\"M50 180H350V20Z\"",
        "d=\"M110 100H290\" transform=\"rotate(90)\" transform-origin=\"200 100\"" to "d=\"M200 10V190\"",
        "d=\"M110 100H290\" transform=\"scale(1.5)\" transform-origin=\"center\"" to "d=\"M65 100H335\"",
    )
