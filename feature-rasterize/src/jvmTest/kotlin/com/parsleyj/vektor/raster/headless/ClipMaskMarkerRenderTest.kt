package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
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
    /** @covers SVG11.14.3.09, SVG11.14.3.14 */
    @Test
    fun `text and shapes in one clip contribute their union`() {
        val first = """<text x="12" y="62" font-size="54">AB</text>"""
        val second = """<text x="110" y="82" font-size="42">CD</text>"""
        val shape = """<rect x="36" y="30" width="72" height="48"/>"""
        for (content in listOf(first, first + second, first + shape, first + shape + second)) {
            assertSamePicture(body = textClip(content = content), reference = content)
        }
    }

    /** @covers SVG11.14.3.10 */
    @Test
    fun `a direct use of text clips at the copy position`() {
        val source = """<defs><text id="letters" x="12" y="62" font-size="54">AB</text></defs>"""
        val use = """<use href="#letters" x="20" transform="translate(7 5)"/>"""
        assertSamePicture(body = source + textClip(content = use), reference = source + use)
    }

    @Test
    fun `text clip uses normal layout for spans position lists anchor and textPath`() {
        val path = """<defs><path id="baseline" d="M75 78 Q125 30 190 70"/></defs>"""
        val positioned =
            """<text x="38 62" dx="2 -1" rotate="5 -14 10" y="33" font-size="24" text-anchor="middle">""" +
                """AB<tspan dx="4" font-size="18">CD</tspan></text>"""
        val onPath = """<text font-size="25"><textPath href="#baseline" startOffset="12%">ABCD</textPath></text>"""
        assertSamePicture(body = path + textClip(content = positioned + onPath), reference = path + positioned + onPath)
    }

    @Test
    fun `clip text ignores paint and effects and respects display and visibility`() {
        val defs =
            """<linearGradient id="clear"><stop stop-opacity="0"/></linearGradient>""" +
                """<mask id="empty"/><filter id="offset"><feOffset dx="100"/></filter>"""
        val visible = """<text x="12" y="62" font-size="54">AB</text>"""
        val hidden =
            """<text x="100" y="64" font-size="48" display="none">CD</text>""" +
                """<text x="100" y="64" font-size="48" visibility="hidden">EF</text>"""
        for (fill in listOf("none", "transparent", "url(#clear)", "red")) {
            val styled =
                visible.replace(
                    oldValue = "<text",
                    newValue =
                        """<text fill="$fill" opacity="0" fill-opacity="0" stroke="red" stroke-width="20"""" +
                            """ mask="url(#empty)" filter="url(#offset)" """,
                )
            assertSamePicture(body = defs + textClip(content = styled + hidden), reference = visible)
        }
    }

    @Test
    fun `mixed clips use clip-rule for shapes`() {
        val outline = """<path d="M10 10h70v70H10z M25 25h40v40H25z" """
        val letters = """<text x="100" y="62" font-size="54">AB</text>"""
        assertSamePicture(
            body = textClip(content = """${outline}clip-rule="evenodd" fill-rule="nonzero"/>$letters"""),
            reference = """${outline}fill-rule="evenodd"/>$letters""",
        )
    }

    @Test
    fun `clip text follows bounding box and the transforms of clip child and subject`() {
        val clip =
            """<clipPath id="textClip" clipPathUnits="objectBoundingBox" transform="translate(4 2)">""" +
                """<text x="12" y="62" font-size="54" transform="scale(.008 .012)">AB</text></clipPath>"""
        val subject =
            """<rect x="20" y="10" width="100" height="70" transform="translate(10 5)" clip-path="url(#textClip)"/>"""
        val visible =
            """<text x="12" y="62" font-size="54" transform="translate(34 17) scale(.8 .84)">AB</text>"""
        assertSamePicture(body = clip + subject, reference = visible)
    }

    @Test
    fun `text on either level of an intersecting clip limits the output`() {
        val letters = """<text x="12" y="62" font-size="54">AB</text>"""
        val half = """<rect width="56" height="100"/>"""
        val reference = """<clipPath id="half">$half</clipPath><g clip-path="url(#half)">$letters</g>"""
        for (pair in listOf(letters to half, half to letters)) {
            val content = pair.first
            val intersection = pair.second
            val defs = """<clipPath id="intersection">$intersection</clipPath>"""
            val childClipped = content.replaceFirst(oldValue = " ", newValue = """ clip-path="url(#intersection)" """)
            assertSamePicture(body = defs + textClip(content = childClipped), reference = reference)
            assertSamePicture(
                body =
                    defs +
                        textClip(
                            content = content,
                        ).replace(
                            oldValue = """id="textClip"""",
                            newValue = """id="textClip" clip-path="url(#intersection)"""",
                        ),
                reference = reference,
            )
        }
    }

    @Test
    fun `text clip happens after filter and before mask opacity and blend`() {
        val letters = """<text x="20" y="62" font-size="54">AB</text>"""
        val shift = """<filter id="shift" filterUnits="userSpaceOnUse" width="200" height="100"><feOffset dx="30"/></filter>"""
        val subject = """<rect y="20" width="80" height="50" fill="#68f" filter="url(#shift)"/>"""
        val outer = """mask="url(#m)" opacity=".55" style="mix-blend-mode:screen""""
        val partialMask = mask(x = "0", y = "0", width = "75", height = "100")
        val clipped = subject.replace(oldValue = "/>", newValue = """ clip-path="url(#textClip)" $outer/>""")
        val reference = """<clipPath id="shifted"><rect x="30" y="20" width="80" height="50"/></clipPath>"""
        assertSamePictureExceptEdges(
            body = BACKDROP + partialMask + shift + textClip(content = letters, subject = clipped),
            reference =
                BACKDROP + partialMask + reference +
                    """<g $outer><g fill="#68f" clip-path="url(#shifted)">$letters</g></g>""",
        )
    }

    @Test
    fun `text clips image pixels`() {
        val letters = """<text x="12" y="62" font-size="54">AB</text>"""
        val image =
            """<image width="200" height="100" preserveAspectRatio="none" clip-path="url(#textClip)" """ +
                """href="data:image/svg+xml,%3Csvg%20xmlns='http://www.w3.org/2000/svg'%20width='2'%20height='2'%3E""" +
                """%3Crect%20width='2'%20height='2'/%3E%3C/svg%3E"/>"""
        assertSamePicture(body = textClip(content = letters, subject = image), reference = letters)
    }

    @Test
    fun `a group and text retain their paint inside a text clip`() {
        val letters = """<text x="12" y="62" font-size="54">AB</text>"""
        val reference = """<g fill="red">$letters</g>"""
        assertSamePicture(
            body =
                textClip(
                    content = letters,
                    subject = """<g clip-path="url(#textClip)"><rect width="200" height="100" fill="red"/></g>""",
                ),
            reference = reference,
        )
        assertSamePictureExceptEdges(
            body =
                textClip(
                    content = letters,
                    subject =
                        letters.replace(
                            oldValue = "<text",
                            newValue = """<text fill="red" clip-path="url(#textClip)"""",
                        ),
                ),
            reference = reference,
        )
    }

    /** @covers SVG11.14.3.15 */
    @Test
    fun `empty text hides its target and a clip cycle keeps its nonrecursive coverage`() {
        val letters = """<text x="12" y="62" font-size="54">AB</text>"""
        assertSamePicture(
            body = BACKDROP + textClip(content = """<text x="12" y="62" font-size="54"></text>"""),
            reference = BACKDROP,
        )
        val recursive =
            textClip(
                content = letters,
            ).replace(oldValue = """id="textClip"""", newValue = """id="textClip" clip-path="url(#textClip)"""")
        assertSamePicture(body = recursive, reference = letters)
    }

    // ---- mask regions in user space ----------------------------------------------

    @Test
    fun `a mask region of 100 percent of the viewport shows the whole element`() {
        val rect = """<rect x="100" y="40" width="40" height="40" """

        assertSamePicture(
            body = """${mask(x = "0", y = "0", width = "100%", height = "100%")}$rect mask="url(#m)"/>""",
            reference = "$rect/>",
        )
        assertSamePicture(
            body = """${mask(x = "60%", y = "0", width = "100%", height = "100%")}$rect mask="url(#m)"/>""",
            reference = """<rect x="120" y="40" width="20" height="40"/>""",
        )
        assertSamePicture(
            body = """${mask(x = "110", y = "50", width = "20", height = "20")}$rect mask="url(#m)"/>""",
            reference = """<rect x="110" y="50" width="20" height="20"/>""",
        )
    }

    @Test
    fun `a mask region in percentages measures the viewport it stands in`() {
        val mask = mask(x = "0", y = "0", width = "100%", height = "100%")
        val rect = """<rect x="300" y="300" width="100" height="100" """
        val nested = """<svg x="100" width="100" height="100" viewBox="0 0 400 400">"""

        assertSamePicture(body = """$nested$mask$rect mask="url(#m)"/></svg>""", reference = "$nested$rect/></svg>")
    }

    @Test
    fun `a mask region in percentages inside a symbol measures the viewport around the symbol`() {
        val masked = """${mask(
            x = "0",
            y = "0",
            width = "100%",
            height = "100%",
        )}<rect x="150" y="50" width="100" height="100" mask="url(#m)"/>"""
        val symbol = """<symbol id="s" viewBox="0 0 400 400">$masked</symbol>"""
        val use = """<use href="#s" width="100" height="100"/>"""
        val upperLeftQuarter = """<svg width="100" height="100" viewBox="0 0 400 400"><rect x="150" y="50" width="50" height="50"/></svg>"""

        assertSamePicture(body = symbol + use, reference = upperLeftQuarter)
        assertSamePicture(body = use + symbol, reference = upperLeftQuarter)
    }

    @Test
    fun `a user-space mask without a region keeps markers and filter spread`() {
        val shift = """<filter id="f" filterUnits="userSpaceOnUse" width="200" height="100"><feOffset dx="40" dy="0"/></filter>"""
        val shifted = """$shift<rect x="20" y="20" width="30" height="30" filter="url(#f)" """
        val line = """$TALL_MARKER<path d="M100 20h20" stroke="blue" stroke-width="4" marker-end="url(#k)" """

        for (drawn in listOf(shifted, line)) {
            assertSamePicture(body = """$FULL_MASK$drawn mask="url(#m)"/>""", reference = "$drawn/>")
            assertSamePicture(body = """$FULL_MASK<g mask="url(#m)">$drawn/></g>""", reference = "$drawn/>")
        }
    }

    @Test
    fun `a pattern tile in percentages measures the viewport`() {
        val rect = """<rect x="100" y="40" width="100" height="60" fill="url(#p)"/>"""
        val nested = """<svg width="100" height="100" viewBox="80 20 100 80">"""

        assertSamePicture(
            body = pattern(width = "50%", height = "50%") + rect,
            reference =
                pattern(width = "100", height = "50") + rect,
        )
        assertSamePicture(
            body = "$nested${pattern(width = "50%", height = "50%")}$rect</svg>",
            reference = "$nested${pattern(width = "50", height = "40")}$rect</svg>",
        )
    }

    @Test
    fun `a non-scaling stroke in a mask follows the transform of its own element`() {
        val masked = """<rect width="200" height="100" mask="url(#m)"/>"""
        val stroke = """stroke="#fff" stroke-width="8" vector-effect="non-scaling-stroke"/></mask>"""

        assertSamePicture(
            body = """<mask id="m"><path d="M10 10h20" transform="scale(4)" $stroke$masked""",
            reference = """<mask id="m"><path d="M40 40h80" $stroke$masked""",
        )
    }

    // ---- markers inside groups ---------------------------------------------------

    @Test
    fun `markers are whole inside a group with opacity or a filter`() {
        val line = """<path d="M100 20h20" stroke="blue" stroke-width="4" marker-end="url(#k)"/>"""

        assertSamePicture(body = """$TALL_MARKER<g opacity=".99">$line</g>""", reference = TALL_MARKER + line)
        assertSamePicture(
            body = """$TALL_MARKER$NO_SHIFT<g filter="url(#f)">$line</g>""",
            reference =
                TALL_MARKER + line,
        )
    }

    @Test
    fun `transform and opacity and mask and clip and filter of a shape cover its markers`() {
        val mask = mask(x = "0", y = "0", width = "45", height = "100")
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
                val shape = SHAPE.replace(oldValue = "/>", newValue = """ paint-order="$order"/>""")

                assertSamePicture(
                    body =
                        BACKDROP + SQUARE_MARKER + mask + clip + NO_SHIFT +
                            shape.replace(oldValue = "/>", newValue = " $attribute/>"),
                    reference = "$BACKDROP$SQUARE_MARKER$mask$clip$NO_SHIFT<g $attribute>$shape</g>",
                    message = "$order with $attribute",
                )
            }
        }
    }

    @Test
    fun `a hidden shape draws no markers`() {
        val dot = """<rect width="5" height="5"/>"""
        for (value in listOf("hidden", "collapse")) {
            assertSamePicture(
                body =
                    SQUARE_MARKER + SHAPE.replace(oldValue = "/>", newValue = """ visibility="$value"/>""") + dot,
                reference = dot,
            )
            assertSamePicture(body = """$SQUARE_MARKER<g visibility="$value">$SHAPE</g>$dot""", reference = dot)
        }
    }

    // ---- paint-order -------------------------------------------------------------

    @Test
    fun `fill and stroke and markers paint in each of the six orders`() {
        for (order in PAINT_ORDERS) {
            val layers =
                order.split(" ").joinToString(separator = "") { slot ->
                    when (slot) {
                        "fill" -> """<path d="$OUTLINE" fill="#0c0"/>"""
                        "stroke" -> """<path d="$OUTLINE" fill="none" stroke="#00f" stroke-width="10"/>"""
                        else -> """<path d="M30 40h20v20h-20zM90 70h20v20h-20z" fill="red"/>"""
                    }
                }

            assertSamePicture(
                body =
                    SQUARE_MARKER + SHAPE.replace(oldValue = "/>", newValue = """ paint-order="$order"/>"""),
                reference = layers,
                message = order,
            )
        }
    }

    // ---- nested viewports --------------------------------------------------------

    @Test
    fun `overflow from a rule shows the content of a nested svg and of a symbol`() {
        val content = """width="20" height="20"><rect width="60" height="60"/></svg>"""

        assertSamePicture(
            body = """<style>.v{overflow:visible}</style><svg class="v" $content""",
            reference = """<rect width="60" height="60"/>""",
        )
        assertSamePicture(
            body = """<style>.v{overflow:hidden}</style><svg class="v" overflow="visible" $content""",
            reference = """<rect width="20" height="20"/>""",
        )
        assertSamePicture(
            body =
                """<style>.v{overflow:visible}</style><symbol id="s" class="v"><rect width="60" height="60"/></symbol>""" +
                    """<use href="#s" width="20" height="20"/>""",
            reference = """<rect width="60" height="60"/>""",
        )
    }
}

private const val OUTLINE = "M40 50H140L100 80"

private const val SHAPE = """<path d="$OUTLINE" fill="#0c0" stroke="#00f" stroke-width="10" marker-start="url(#k)" marker-end="url(#k)"/>"""

private const val BACKDROP = """<rect width="200" height="100" fill="#fc8"/>"""

private fun textClip(
    content: String,
    subject: String = """<rect width="200" height="100" clip-path="url(#textClip)"/>""",
): String = """<clipPath id="textClip">$content</clipPath>$subject"""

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
    val expected = picture(body = reference)
    val painted = pixels { x, y -> expected[x, y].alpha > 0f }
    assertTrue(actual = painted > 0, message = "the reference paints nothing: $reference")
    val actual = picture(body = body)
    val differing =
        pixels { x, y ->
            val a = actual[x, y]
            val b = expected[x, y]
            maxOf(
                a = abs(x = a.red - b.red),
                abs(x = a.green - b.green),
                abs(x = a.blue - b.blue),
                abs(
                    x =
                        a.alpha - b.alpha,
                ),
            ) >
                CHANNEL_TOLERANCE
        }
    assertEquals(expected = 0, actual = differing, message = "differing pixels of $painted painted: $message")
}

/** A glyph clipped by itself multiplies the coverage of its anti-aliased edge. */
private fun assertSamePictureExceptEdges(
    body: String,
    reference: String,
) {
    val actual = picture(body = body)
    val expected = picture(body = reference)
    val differing =
        pixels { x, y ->
            val color = expected[x, y]
            val inside = x in 2 until PICTURE_WIDTH - 2 && y in 2 until PICTURE_HEIGHT - 2
            inside &&
                (-2..2).all { dx ->
                    (-2..2).all { dy -> colorDistance(a = color, b = expected[x + dx, y + dy]) <= CHANNEL_TOLERANCE }
                } && colorDistance(a = color, b = actual[x, y]) > CHANNEL_TOLERANCE
        }
    assertEquals(expected = 0, actual = differing, message = "interior pixels differ: $body")
}

private fun colorDistance(
    a: androidx.compose.ui.graphics.Color,
    b: androidx.compose.ui.graphics.Color,
): Float =
    maxOf(
        a = abs(x = a.red - b.red),
        abs(x = a.green - b.green),
        abs(x = a.blue - b.blue),
        abs(
            x =
                a.alpha - b.alpha,
        ),
    )

/** Anti-aliasing and the 1% of `opacity=".99"` stay below this. */
private const val CHANNEL_TOLERANCE = 8f / 255f

private const val PICTURE_WIDTH = 400

private const val PICTURE_HEIGHT = 200

private fun picture(body: String): PixelMap =
    runBlocking {
        VektorRasterizer.rasterizeSvg(
            xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">$body</svg>""",
            size = PixelSize(width = PICTURE_WIDTH, height = PICTURE_HEIGHT),
        )
    }.bitmap.toRasterPixelMap()

private fun pixels(matches: (Int, Int) -> Boolean): Int =
    (0 until PICTURE_HEIGHT).sumOf { y -> (0 until PICTURE_WIDTH).count { x -> matches(x, y) } }
