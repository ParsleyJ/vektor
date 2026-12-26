package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Masks, markers and nested viewports, each drawn next to a second document
 * that says the same thing in another way: the pictures must agree.
 *
 * Every picture is a 200 by 100 user unit canvas on 400 by 200 pixels.
 */
class ClipMaskMarkerRenderTest {
    // ---- mask regions in user space ----------------------------------------------

    @Test
    fun `a mask region of 100 percent of the viewport shows the whole element`() {
        val rect = """<rect x="100" y="40" width="40" height="40" """

        assertSamePicture("""${mask("0", "0", "100%", "100%")}$rect mask="url(#m)"/>""", "$rect/>")
        assertSamePicture(
            """${mask("60%", "0", "100%", "100%")}$rect mask="url(#m)"/>""",
            """<rect x="120" y="40" width="20" height="40"/>""",
        )
        assertSamePicture("""${mask("110", "50", "20", "20")}$rect mask="url(#m)"/>""", """<rect x="110" y="50" width="20" height="20"/>""")
    }

    @Test
    fun `a mask region in percentages measures the viewport it stands in`() {
        val mask = mask("0", "0", "100%", "100%")
        val rect = """<rect x="300" y="300" width="100" height="100" """
        val nested = """<svg x="100" width="100" height="100" viewBox="0 0 400 400">"""

        assertSamePicture("""$nested$mask$rect mask="url(#m)"/></svg>""", "$nested$rect/></svg>")
    }

    @Test
    fun `a mask region in percentages inside a symbol measures the viewport around the symbol`() {
        val masked = """${mask("0", "0", "100%", "100%")}<rect x="150" y="50" width="100" height="100" mask="url(#m)"/>"""
        val symbol = """<symbol id="s" viewBox="0 0 400 400">$masked</symbol>"""
        val use = """<use href="#s" width="100" height="100"/>"""
        val upperLeftQuarter = """<svg width="100" height="100" viewBox="0 0 400 400"><rect x="150" y="50" width="50" height="50"/></svg>"""

        assertSamePicture(symbol + use, upperLeftQuarter)
        assertSamePicture(use + symbol, upperLeftQuarter)
    }

    @Test
    fun `a user-space mask without a region keeps markers and filter spread`() {
        val shift = """<filter id="f" filterUnits="userSpaceOnUse" width="200" height="100"><feOffset dx="40" dy="0"/></filter>"""
        val shifted = """$shift<rect x="20" y="20" width="30" height="30" filter="url(#f)" """
        val line = """$TALL_MARKER<path d="M100 20h20" stroke="blue" stroke-width="4" marker-end="url(#k)" """

        for (drawn in listOf(shifted, line)) {
            assertSamePicture("""$FULL_MASK$drawn mask="url(#m)"/>""", "$drawn/>")
            assertSamePicture("""$FULL_MASK<g mask="url(#m)">$drawn/></g>""", "$drawn/>")
        }
    }

    @Test
    fun `a pattern tile in percentages measures the viewport`() {
        val rect = """<rect x="100" y="40" width="100" height="60" fill="url(#p)"/>"""
        val nested = """<svg width="100" height="100" viewBox="80 20 100 80">"""

        assertSamePicture(pattern("50%", "50%") + rect, pattern("100", "50") + rect)
        assertSamePicture("$nested${pattern("50%", "50%")}$rect</svg>", "$nested${pattern("50", "40")}$rect</svg>")
    }

    @Test
    fun `a non-scaling stroke in a mask follows the transform of its own element`() {
        val masked = """<rect width="200" height="100" mask="url(#m)"/>"""
        val stroke = """stroke="#fff" stroke-width="8" vector-effect="non-scaling-stroke"/></mask>"""

        assertSamePicture(
            """<mask id="m"><path d="M10 10h20" transform="scale(4)" $stroke$masked""",
            """<mask id="m"><path d="M40 40h80" $stroke$masked""",
        )
    }

    // ---- markers inside groups ---------------------------------------------------

    @Test
    fun `markers are whole inside a group with opacity or a filter`() {
        val line = """<path d="M100 20h20" stroke="blue" stroke-width="4" marker-end="url(#k)"/>"""

        assertSamePicture("""$TALL_MARKER<g opacity=".99">$line</g>""", TALL_MARKER + line)
        assertSamePicture("""$TALL_MARKER$NO_SHIFT<g filter="url(#f)">$line</g>""", TALL_MARKER + line)
    }

    @Test
    fun `transform and opacity and mask and clip and filter of a shape cover its markers`() {
        val mask = mask("0", "0", "45", "100")
        val clip = """<clipPath id="c"><rect width="45" height="100"/></clipPath>"""
        val attributes =
            listOf(
                """transform="translate(20 10) scale(.5)"""",
                """opacity=".5"""",
                """mask="url(#m)"""",
                """clip-path="url(#c)"""",
                """filter="url(#f)"""",
                """style="mix-blend-mode:multiply"""",
            )
        for (order in PAINT_ORDERS) {
            for (attribute in attributes) {
                val shape = SHAPE.replace("/>", """ paint-order="$order"/>""")

                assertSamePicture(
                    BACKDROP + SQUARE_MARKER + mask + clip + NO_SHIFT + shape.replace("/>", " $attribute/>"),
                    "$BACKDROP$SQUARE_MARKER$mask$clip$NO_SHIFT<g $attribute>$shape</g>",
                    "$order with $attribute",
                )
            }
        }
    }

    @Test
    fun `a hidden shape draws no markers`() {
        val dot = """<rect width="5" height="5"/>"""
        for (value in listOf("hidden", "collapse")) {
            assertSamePicture(SQUARE_MARKER + SHAPE.replace("/>", """ visibility="$value"/>""") + dot, dot)
            assertSamePicture("""$SQUARE_MARKER<g visibility="$value">$SHAPE</g>$dot""", dot)
        }
    }

    // ---- paint-order -------------------------------------------------------------

    @Test
    fun `fill and stroke and markers paint in each of the six orders`() {
        for (order in PAINT_ORDERS) {
            val layers =
                order.split(" ").joinToString("") { slot ->
                    when (slot) {
                        "fill" -> """<path d="$OUTLINE" fill="#0c0"/>"""
                        "stroke" -> """<path d="$OUTLINE" fill="none" stroke="#00f" stroke-width="10"/>"""
                        else -> """<path d="M30 40h20v20h-20zM90 70h20v20h-20z" fill="red"/>"""
                    }
                }

            assertSamePicture(SQUARE_MARKER + SHAPE.replace("/>", """ paint-order="$order"/>"""), layers, order)
        }
    }

    // ---- nested viewports --------------------------------------------------------

    @Test
    fun `overflow from a rule shows the content of a nested svg and of a symbol`() {
        val content = """width="20" height="20"><rect width="60" height="60"/></svg>"""

        assertSamePicture("""<style>.v{overflow:visible}</style><svg class="v" $content""", """<rect width="60" height="60"/>""")
        assertSamePicture(
            """<style>.v{overflow:hidden}</style><svg class="v" overflow="visible" $content""",
            """<rect width="20" height="20"/>""",
        )
        assertSamePicture(
            """<style>.v{overflow:visible}</style><symbol id="s" class="v"><rect width="60" height="60"/></symbol>""" +
                """<use href="#s" width="20" height="20"/>""",
            """<rect width="60" height="60"/>""",
        )
    }
}

private const val OUTLINE = "M40 50H140L100 80"

private const val SHAPE = """<path d="$OUTLINE" fill="#0c0" stroke="#00f" stroke-width="10" marker-start="url(#k)" marker-end="url(#k)"/>"""

private const val BACKDROP = """<rect width="200" height="100" fill="#fc8"/>"""

private const val SQUARE_MARKER =
    """<marker id="k" markerUnits="userSpaceOnUse" markerWidth="20" markerHeight="20" refX="10" refY="10">""" +
        """<rect width="20" height="20" fill="red"/></marker>"""

private const val TALL_MARKER =
    """<marker id="k" markerUnits="userSpaceOnUse" markerWidth="60" markerHeight="10" refX="0" refY="5" orient="90" overflow="visible">""" +
        """<rect width="60" height="10" fill="#ffcc00"/></marker>"""

/** Shows everything within its region, which it leaves to the defaults. */
private const val FULL_MASK =
    """<mask id="m" maskUnits="userSpaceOnUse"><rect x="-50" y="-50" width="300" height="300" fill="#fff"/></mask>"""

private const val NO_SHIFT =
    """<filter id="f" filterUnits="userSpaceOnUse" x="-400" y="-400" width="1200" height="1200"><feOffset dx="0" dy="0"/></filter>"""

private val PAINT_ORDERS =
    listOf(
        "fill stroke markers",
        "stroke fill markers",
        "fill markers stroke",
        "stroke markers fill",
        "markers fill stroke",
        "markers stroke fill",
    )

private fun mask(
    x: String,
    y: String,
    width: String,
    height: String,
): String =
    """<mask id="m" maskUnits="userSpaceOnUse" x="$x" y="$y" width="$width" height="$height">""" +
        """<rect width="400" height="400" fill="#fff"/></mask>"""

private fun pattern(
    width: String,
    height: String,
): String =
    """<pattern id="p" patternUnits="userSpaceOnUse" width="$width" height="$height">""" +
        """<circle cx="20" cy="20" r="20"/></pattern>"""

private fun assertSamePicture(
    body: String,
    reference: String,
    message: String = body,
) {
    val expected = picture(reference)
    val painted = pixels { x, y -> expected[x, y].alpha > 0f }
    assertTrue(painted > 0, "the reference paints nothing: $reference")
    val actual = picture(body)
    val differing =
        pixels { x, y ->
            val a = actual[x, y]
            val b = expected[x, y]
            maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue), abs(a.alpha - b.alpha)) > CHANNEL_TOLERANCE
        }
    assertEquals(0, differing, "differing pixels of $painted painted: $message")
}

/** Anti-aliasing and the 1% of `opacity=".99"` stay below this. */
private const val CHANNEL_TOLERANCE = 8f / 255f

private const val PICTURE_WIDTH = 400

private const val PICTURE_HEIGHT = 200

private fun picture(body: String): PixelMap =
    runBlocking {
        VektorRasterizer.rasterizeSvg(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">$body</svg>""",
            IntSize(PICTURE_WIDTH, PICTURE_HEIGHT),
        )
    }.bitmap.toPixelMap()

private fun pixels(matches: (Int, Int) -> Boolean): Int =
    (0 until PICTURE_HEIGHT).sumOf { y -> (0 until PICTURE_WIDTH).count { x -> matches(x, y) } }
