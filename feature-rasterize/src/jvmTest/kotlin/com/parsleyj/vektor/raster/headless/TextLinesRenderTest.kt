package com.parsleyj.vektor.raster.headless

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pixel evidence for the white space between pieces of text: a space or a line break between two
 * `<tspan>` separates words, and the one between two lines of a text shifts and paints nothing.
 */
class TextLinesRenderTest {
    @Test
    fun `a space or a line break between two pieces of text is drawn`() {
        val whole = "<text $FONT x=\"20\" y=\"100\">Hello world</text>"
        val pieces =
            listOf(
                "<tspan>Hello</tspan> <tspan>world</tspan>",
                "<tspan>Hello</tspan>\n<tspan>world</tspan>",
                "\n  <a xlink:href=\"#a\">\n    Hello\n  </a>\n  <tspan>world</tspan>\n",
                "<tspan rotate=\"0\">Hello</tspan> <tspan>world</tspan>",
            )

        val different =
            pieces.filter {
                RenderTestSupport.differingPixels(
                    first = whole,
                    second = "<text $FONT x=\"20\" y=\"100\">$it</text>",
                ) !=
                    0
            }

        assertEquals(expected = emptyList(), actual = different)
    }

    @Test
    fun `a text with each line on its own looks as one without white space`() {
        val styles =
            listOf("start", "middle", "end").map { "text-anchor=\"$it\" text-decoration=\"underline overline\"" } +
                listOf("rotate=\"0\" text-anchor=\"middle\"", "writing-mode=\"tb\" text-anchor=\"middle\"")
        val different =
            styles.flatMap { style ->
                LINES
                    .filter { lines ->
                        val tight = "$PATHS<text $FONT $style>${lines.joinToString(separator = "")}</text>"
                        val pretty = "$PATHS<text $FONT $style>\n    ${lines.joinToString(
                            separator = "\n    ",
                        )}\n</text>"
                        RenderTestSupport.differingPixels(first = tight, second = pretty) != 0
                    }.map { lines -> style to lines }
            }

        assertEquals(expected = emptyList(), actual = different)
    }
}

private const val FONT: String = "font-family=\"monospace\" font-size=\"20\""

private const val PATHS: String = "<defs><path id=\"p\" d=\"M0 60Q200 20 400 60\"/><path id=\"q\" d=\"M0 120Q200 80 400 120\"/></defs>"

private val LINES: List<List<String>> =
    listOf(
        listOf(
            "<tspan x=\"200\" y=\"60\">First line</tspan>",
            "<tspan x=\"200\" y=\"90\">Second</tspan>",
            "<tspan x=\"200\" y=\"120\">Third one</tspan>",
        ),
        listOf(
            "<textPath xlink:href=\"#p\" startOffset=\"50%\">First line</textPath>",
            "<textPath xlink:href=\"#q\" startOffset=\"50%\">Second</textPath>",
            "<tspan x=\"200\" y=\"180\">Third one</tspan>",
        ),
        listOf(
            "<tspan x=\"200\" y=\"180\">First line</tspan>",
            "<textPath xlink:href=\"#p\" startOffset=\"50%\">Second</textPath>",
        ),
    )
