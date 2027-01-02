package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.raster.headless.RenderTestSupport.differingPixels
import com.parsleyj.vektor.raster.headless.RenderTestSupport.pixelsOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pixel evidence for the paint of text: gradients, patterns, fallback colours and outlines, in every
 * way a text can be laid out.
 *
 * A paint server of one colour must look like that colour, which needs no picture to compare with.
 */
class TextPaintRenderTest {
    @Test
    fun `text filled with a paint server is drawn in every layout`() {
        assertEquals(
            expected = emptyList(),
            actual =
                layoutsThatDiffer(colourPaint = "fill=\"$GREEN\"") {
                    "fill=\"url(#$it)\""
                },
        )
    }

    @Test
    fun `text outlined with a paint server is drawn in every layout`() {
        assertEquals(
            expected = emptyList(),
            actual =
                layoutsThatDiffer(colourPaint = "$OUTLINE stroke=\"$GREEN\"") {
                    "$OUTLINE stroke=\"url(#$it)\""
                },
        )
    }

    /** Red up to the middle of the text and blue after it, so three red letters come before three blue ones. */
    @Test
    fun `a gradient spans the letters as they are drawn`() {
        val wrong =
            listOf(
                Halved(
                    layout = "<text $FONT x=\"20\" y=\"100\" PAINT>MMM<tspan>MMM</tspan></text>",
                    middle =
                        20 + 3 * LETTER_WIDTH,
                ),
                Halved(
                    layout = "<text $FONT x=\"20\" y=\"100\">MMM<tspan PAINT>MMM</tspan></text>",
                    middle =
                        20 + 3 * LETTER_WIDTH,
                ),
                Halved(
                    layout = "<text $FONT x=\"200\" y=\"100\" PAINT text-anchor=\"middle\">MMMMMM</text>",
                    middle = 200,
                ),
                Halved(
                    layout = "<text $FONT x=\"40\" y=\"100\" PAINT textLength=\"300\" lengthAdjust=\"spacingAndGlyphs\">MM</text>",
                    middle = 190,
                ),
                Halved(
                    layout = "<text $FONT PAINT><textPath xlink:href=\"#line\">MMMMMM</textPath></text>",
                    middle =
                        20 + 3 * LETTER_WIDTH,
                ),
            ).filter { text ->
                val drawn =
                    pixelsOf(
                        content =
                            DEFS + text.layout.replace(oldValue = "PAINT", newValue = "fill=\"url(#sides)\""),
                    )
                val blueBefore = drawn.count(columns = 0 until text.middle - 2) { it.blue - it.red > LIGHT }
                val redAfter = drawn.count(columns = text.middle + 2 until drawn.width) { it.red - it.blue > LIGHT }
                val blue = drawn.count { it.blue - it.red > LIGHT }
                blueBefore != 0 || redAfter != 0 || blue == 0
            }

        assertEquals(expected = emptyList(), actual = wrong.map { it.layout })
    }

    @Test
    fun `text falls back to the colour after a missing paint server`() {
        val expected = text(attributes = "fill=\"#aa0000\" stroke=\"#0000ff\"")
        val fallback = text(attributes = "fill=\"url(#missing) #aa0000\" stroke=\"url(#missing) #0000ff\"")

        assertEquals(expected = 0, actual = differingPixels(first = expected, second = fallback))
    }

    @Test
    fun `an outline leaves the inside of the letters empty`() {
        val filled = pixelsOf(content = text(attributes = "fill=\"#0000ff\""))
        val outlined = pixelsOf(content = text(attributes = "fill=\"none\" stroke=\"#0000ff\" stroke-width=\"2\""))

        val outside = filled.countWith(other = outlined) { fill, outline -> fill.red > LIGHT && outline.red < DARK }
        val inside = filled.countWith(other = outlined) { fill, outline -> fill.red < DARK && outline.red > LIGHT }

        assertTrue(actual = outside > 0, message = "the outline does not go around the letters")
        assertTrue(actual = inside > 0, message = "the outline covers the whole letters")
    }

    @Test
    fun `the paint order decides whether the outline covers the letters`() {
        val letters = pixelsOf(content = text(attributes = "fill=\"#0000ff\"")).count { it.red < DARK }
        val outlineLast =
            pixelsOf(
                content = text(attributes = "fill=\"#0000ff\" $WIDE_OUTLINE"),
            ).count { it.red < DARK }
        val outlineFirst =
            pixelsOf(content = text(attributes = "fill=\"#0000ff\" $WIDE_OUTLINE paint-order=\"stroke\"")).count {
                it.red <
                    DARK
            }

        assertTrue(actual = outlineLast < letters / 2, message = "$outlineLast of $letters")
        assertEquals(expected = letters, actual = outlineFirst)
    }

    /**
     * Text of blank letters shows its lines alone.
     *
     * @covers SVG11.10.12.03
     */
    @Test
    fun `underline and overline lie below the letters and a line through them above`() {
        val style = "fill=\"#0000ff\" $DARK_OUTLINE"
        val letters = text(attributes = style, content = "gÅg")

        val wrong =
            listOf("underline", "overline", "line-through").filter { name ->
                val line = text(attributes = "$style text-decoration=\"$name\"", content = BLANKS)
                val order =
                    if (name == "line-through") {
                        letters + line
                    } else {
                        line + letters
                    }
                differingPixels(
                    first = order,
                    second = text(attributes = "$style text-decoration=\"$name\"", content = "gÅg"),
                ) !=
                    0
            }

        assertEquals(expected = emptyList(), actual = wrong)
        assertTrue(
            actual =
                differingPixels(
                    first = text(attributes = style, content = "ggg"),
                    second = text(attributes = "$style text-decoration=\"underline\"", content = "ggg"),
                ) >
                    0,
        )
    }

    /** @covers SVG11.10.12.02 */
    @Test
    fun `a line has the fill and the outline of the element that declares it`() {
        val around = "fill=\"#ff0000\" $DARK_OUTLINE text-decoration=\"underline\""
        val part = "<tspan fill=\"#0000ff\" stroke=\"none\">gÅg</tspan>"

        assertEquals(
            expected = 0,
            actual =
                differingPixels(
                    first =
                        text(attributes = around, content = BLANKS) +
                            text(attributes = "fill=\"#0000ff\"", content = "gÅg"),
                    second = text(attributes = around, content = part),
                ),
        )
    }

    @Test
    fun `opacity acts on letters and lines of different colours together`() {
        val part = "<tspan fill=\"#0000ff\">gÅg</tspan>"
        val around = "fill=\"#ff0000\" text-decoration=\"underline line-through\""

        assertEquals(
            expected = 0,
            actual =
                differingPixels(
                    first = "<g opacity=\"0.7\">${text(attributes = around, content = part)}</g>",
                    second = text(attributes = "$around opacity=\"0.7\"", content = part),
                ),
        )
    }

    @Test
    fun `a part of a text has an outline of its own`() {
        val parts = "<text $FONT x=\"20\" y=\"100\" fill=\"none\" $WIDE_OUTLINE>M<tspan stroke=\"none\">M</tspan></text>"
        val one = "<text $FONT x=\"20\" y=\"100\" fill=\"none\" $WIDE_OUTLINE>M</text>"

        assertEquals(expected = 0, actual = differingPixels(first = one, second = parts))
    }

    @Test
    fun `opacity acts on the letters and their outline together`() {
        val paints = listOf("fill=\"#0000ff\" $DARK_OUTLINE", "fill=\"url(#gradient)\"", "fill=\"none\" $DARK_OUTLINE")

        val different =
            paints.filter { paint ->
                differingPixels(
                    first = "$DEFS<g opacity=\"0.7\">${text(attributes = paint)}</g>",
                    second =
                        DEFS + text(attributes = "$paint opacity=\"0.7\""),
                ) !=
                    0
            }

        assertEquals(expected = emptyList(), actual = different)
    }
}

/** A text in [layout] whose letters have their middle at [middle]. */
private class Halved(
    val layout: String,
    val middle: Int,
)

/** The layouts and paint servers for which the paint that [serverPaint] gives does not look like [colourPaint]. */
private fun layoutsThatDiffer(
    colourPaint: String,
    serverPaint: (String) -> String,
): List<String> =
    LAYOUTS.flatMap { layout ->
        SERVERS
            .map { DEFS + layout.replace(oldValue = "PAINT", newValue = serverPaint(it)) }
            .filter {
                differingPixels(
                    first = DEFS + layout.replace(oldValue = "PAINT", newValue = colourPaint),
                    second = it,
                ) !=
                    0
            }
    }

private fun text(
    attributes: String,
    content: String = "Man",
): String = "<text $FONT x=\"20\" y=\"100\" $attributes>$content</text>"

private fun PixelMap.count(
    columns: IntRange = 0 until width,
    matches: (Color) -> Boolean,
): Int = columns.sumOf { x -> (0 until height).count { y -> matches(this[x, y]) } }

private fun PixelMap.countWith(
    other: PixelMap,
    matches: (Color, Color) -> Boolean,
): Int = (0 until width * height).count { matches(this[it % width, it / width], other[it % width, it / width]) }

private const val DARK: Float = 0.2f

private const val LIGHT: Float = 0.8f

/** The font is as wide as 0.6 of its size. */
private const val LETTER_WIDTH: Int = 36

/** Three no-break spaces. */
private const val BLANKS: String = "\u00A0\u00A0\u00A0"

private const val FONT: String = "font-family=\"monospace\" font-size=\"60\""

private const val GREEN: String = "#006600"

private const val OUTLINE: String = "fill=\"none\" stroke-width=\"3\""

private const val WIDE_OUTLINE: String = "stroke=\"#ff0000\" stroke-width=\"8\""

private const val DARK_OUTLINE: String = "stroke=\"$GREEN\" stroke-width=\"8\""

/** A tile this wide is drawn in place, not from a bitmap. */
private const val LARGE_TILE: Int = 6000

private val SERVERS: List<String> = listOf("gradient", "rays", "pattern", "large")

private const val DEFS: String =
    "<defs>" +
        "<linearGradient id=\"gradient\"><stop stop-color=\"$GREEN\"/><stop offset=\"1\" stop-color=\"$GREEN\"/></linearGradient>" +
        "<radialGradient id=\"rays\"><stop stop-color=\"$GREEN\"/><stop offset=\"1\" stop-color=\"$GREEN\"/></radialGradient>" +
        "<pattern id=\"pattern\" width=\"10\" height=\"10\" patternUnits=\"userSpaceOnUse\">" +
        "<rect x=\"-5\" y=\"-5\" width=\"20\" height=\"20\" fill=\"$GREEN\"/></pattern>" +
        "<pattern id=\"large\" width=\"$LARGE_TILE\" height=\"$LARGE_TILE\" patternUnits=\"userSpaceOnUse\">" +
        "<rect width=\"$LARGE_TILE\" height=\"$LARGE_TILE\" fill=\"$GREEN\"/></pattern>" +
        "<linearGradient id=\"sides\"><stop offset=\"0.5\" stop-color=\"#ff0000\"/>" +
        "<stop offset=\"0.5\" stop-color=\"#0000ff\"/></linearGradient>" +
        "<path id=\"line\" d=\"M20 100H380\"/>" +
        "<path id=\"p\" d=\"M20 120Q200 20 380 120\"/>" +
        "</defs>"

private val LAYOUTS: List<String> =
    listOf(
        "<text $FONT x=\"20\" y=\"100\" PAINT>Man</text>",
        "<text $FONT x=\"20\" y=\"100\" PAINT rotate=\"20\">Man</text>",
        "<text $FONT x=\"20\" y=\"100\" PAINT textLength=\"200\" lengthAdjust=\"spacingAndGlyphs\">Man</text>",
        "<text $FONT PAINT><textPath xlink:href=\"#p\">Man</textPath></text>",
        "<text $FONT x=\"200\" y=\"20\" PAINT writing-mode=\"tb\">Man</text>",
        "<text $FONT x=\"20\" y=\"100\" PAINT text-decoration=\"underline overline line-through\">Man</text>",
        "<text $FONT x=\"20\" y=\"100\" PAINT transform=\"rotate(10) scale(0.8)\">Man</text>",
        "<text $FONT x=\"20\" y=\"100\"><tspan PAINT>M</tspan>a<tspan PAINT>n</tspan></text>",
    )
