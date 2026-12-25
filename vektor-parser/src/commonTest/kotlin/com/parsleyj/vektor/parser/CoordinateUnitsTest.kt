package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.parser.ParseResult
import kotlinx.coroutines.test.runTest
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** The unit of a coordinate: which ones every attribute takes, and what the others say. */
class CoordinateUnitsTest {
    @Test
    fun `every length of the table changes the drawing`() =
        runTest {
            val unseen = (POSITIONS + LENGTHS).filter { drawing(it.body, "96") == drawing(it.body, "48") }

            assertEquals(emptyList(), unseen.map { it.attribute })
        }

    /** @covers SVG11.7.10.03 */
    @Test
    fun `every length takes every unit of a fixed size in lower and upper case`() =
        runTest {
            val wrong =
                (POSITIONS + LENGTHS).flatMap { length ->
                    val expected = drawing(length.body, "96")
                    ONE_INCH.filter { drawing(length.body, it) != expected }.map { "${length.attribute}=$it" }
                }

            assertEquals(emptyList(), wrong)
        }

    @Test
    fun `a unit of a fixed size gives no issue`() =
        runTest {
            val reported =
                (POSITIONS + LENGTHS).flatMap { length ->
                    ONE_INCH.filter { messages(length.body, it).isNotEmpty() }.map { "${length.attribute}=$it" }
                }

            assertEquals(emptyList(), reported)
        }

    @Test
    fun `a space before the unit makes the value unreadable with one warning`() =
        runTest {
            val wrong = (POSITIONS + LENGTHS).filter { messages(it.body, "1 in").distinct().size != 1 }

            assertEquals(emptyList(), wrong.map { it.attribute })
        }

    @Test
    fun `percentages follow the viewport`() =
        runTest {
            val wrong = POSITIONS.filter { drawing(it.body, "50%") != drawing(it.body, "${it.viewportLength / 2}") }

            assertEquals(emptyList(), wrong.map { it.attribute })
        }

    @Test
    fun `font-relative coordinates use the default font size and say so once`() =
        runTest {
            for (position in POSITIONS) {
                for (value in listOf("2em", "4ex")) {
                    val name = position.attribute.substringAfter(' ')

                    assertEquals(drawing(position.body, "32"), drawing(position.body, value), "${position.attribute}=$value")
                    assertEquals(
                        listOf("$name=\"$value\" is measured with the default font size, not the one of the element"),
                        messages(position.body, value),
                    )
                }
            }
        }

    @Test
    fun `a list of font-relative positions gives one warning`() =
        runTest {
            assertEquals(drawing(LETTERS, "16 32 48"), drawing(LETTERS, "1em 2em 3em"))
            assertEquals(1, messages(LETTERS, "1em 2em 3em").size)
        }

    @Test
    fun `a list keeps what stands before an unreadable position and says so`() =
        runTest {
            assertEquals(drawing(LETTERS, "5 10"), drawing(LETTERS, "5 10 abc 20"))
            assertEquals(
                listOf("could not parse x=\"5 10 abc 20\"; using the first 2 value(s)"),
                messages(LETTERS, "5 10 abc 20"),
            )
        }

    @Test
    fun `a percentage without a viewport is reported`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect x="50%" width="9" height="9"/></svg>""")

            assertEquals(
                listOf("x=\"50%\" needs a viewport size, which the document does not give; treating as unset"),
                result.issues.map { it.message },
            )
        }

    @Test
    fun `a value too large in user units stays unreadable`() =
        runTest {
            val wrong = (POSITIONS + LENGTHS).filter { messages(it.body, "1e38in").distinct().size != 1 }

            assertEquals(emptyList(), wrong.map { it.attribute })
        }

    @Test
    fun `a coordinate in a style sheet takes the same units`() =
        runTest {
            val body = """<style>.a{x:@}</style><rect class="a" width="9" height="9"/>"""
            val expected = drawing("""<rect x="@" width="9" height="9"/>""", "96")

            assertEquals(emptyList(), ONE_INCH.filter { expected !in drawing(body, it) })
        }

    @Test
    fun `the size of the document keeps its unit`() =
        runTest {
            val root = VektorParser.parse("""<svg width="10mm" height="1IN"/>""").doc.root

            assertEquals(listOf(Length(10f, LengthUnit.MM), Length(1f, LengthUnit.IN)), listOf(root.width, root.height))
        }

    @Test
    fun `the miter limit is a number without a unit`() =
        runTest {
            val body = """<path d="M0 0h9" stroke="red" stroke-miterlimit="@"/>"""

            assertEquals(1, messages(body, "9px").distinct().size)
            assertEquals(emptyList(), messages(body, "9"))
        }
}

private class LengthAttribute(
    val attribute: String,
    val body: String,
    val viewportLength: Int = 0,
)

private const val VIEWPORT_WIDTH = 200
private const val VIEWPORT_HEIGHT = 100
private const val PICTURE = "data:image/png;base64,AAAA"
private const val LETTERS = """<text x="@" y="9">abcd</text>"""

/** 96 user units in every unit of a fixed size. */
private val ONE_INCH = listOf("96px", "1in", "2.54cm", "25.4mm", "72pt", "6pc", "96PX", "1IN", "25.4Mm")

/** Attributes read in user units while parsing. */
private val POSITIONS =
    listOf(
        LengthAttribute("rect x", """<rect x="@" width="9" height="9"/>""", VIEWPORT_WIDTH),
        LengthAttribute("rect y", """<rect y="@" width="9" height="9"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("rect width", """<rect width="@" height="9"/>""", VIEWPORT_WIDTH),
        LengthAttribute("rect rx", """<rect rx="@" width="300" height="300"/>""", VIEWPORT_WIDTH),
        LengthAttribute("circle cx", """<circle cx="@" r="9"/>""", VIEWPORT_WIDTH),
        LengthAttribute("ellipse ry", """<ellipse rx="9" ry="@"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("line x2", """<line x2="@" y2="9" stroke="red"/>""", VIEWPORT_WIDTH),
        LengthAttribute("use x", """<use x="@" href="#p"/>""", VIEWPORT_WIDTH),
        LengthAttribute("use y", """<use y="@" href="#p"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("use width", """<use width="@" height="50" href="#s"/>""", VIEWPORT_WIDTH),
        LengthAttribute("use height", """<use width="50" height="@" href="#s"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("image x", """<image x="@" width="9" height="9" href="$PICTURE"/>""", VIEWPORT_WIDTH),
        LengthAttribute("image y", """<image y="@" width="9" height="9" href="$PICTURE"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("image width", """<image width="@" height="9" href="$PICTURE"/>""", VIEWPORT_WIDTH),
        LengthAttribute("image height", """<image width="9" height="@" href="$PICTURE"/>""", VIEWPORT_HEIGHT),
        LengthAttribute("text x", """<text x="@" y="9">ab</text>""", VIEWPORT_WIDTH),
        LengthAttribute("text y", """<text x="9" y="@">ab</text>""", VIEWPORT_HEIGHT),
        LengthAttribute("tspan x", """<text>a<tspan x="@" y="9">b</tspan></text>""", VIEWPORT_WIDTH),
        LengthAttribute("tspan dx", """<text>a<tspan dx="@">b</tspan></text>""", VIEWPORT_WIDTH),
        LengthAttribute("tspan dy", """<text>a<tspan dy="@">b</tspan></text>""", VIEWPORT_HEIGHT),
        LengthAttribute("tref x", """<text>a<tref x="@" href="#t"/></text>""", VIEWPORT_WIDTH),
    )

/** Lengths that have no percentage here, or one that is measured while drawing. */
private val LENGTHS =
    listOf(
        LengthAttribute("nested svg x", """<svg x="@" width="50" height="50"><rect width="9" height="9"/></svg>"""),
        LengthAttribute("nested svg width", """<svg width="@" height="50"><rect width="9" height="9"/></svg>"""),
        LengthAttribute(
            "radialGradient r",
            """<radialGradient id="g" gradientUnits="userSpaceOnUse" r="@"><stop stop-color="red"/><stop offset="1"/></radialGradient>$PAINTED""",
        ),
        LengthAttribute(
            "pattern width",
            """<pattern id="g" patternUnits="userSpaceOnUse" width="@" height="9"><rect width="5" height="5"/></pattern>$PAINTED""",
        ),
        LengthAttribute(
            "marker markerWidth",
            """<marker id="m" markerWidth="@" viewBox="0 0 9 9"><rect width="5" height="5"/></marker><path d="M0 0h9" stroke="red" marker-end="url(#m)"/>""",
        ),
        LengthAttribute(
            "mask width",
            """<mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="@" height="99"><rect width="5" height="5"/></mask><rect width="9" height="9" mask="url(#m)"/>""",
        ),
        LengthAttribute(
            "filter width",
            """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="@" height="99"><feOffset dx="1"/></filter><rect width="9" height="9" filter="url(#f)"/>""",
        ),
        LengthAttribute(
            "feFlood x",
            """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="99" height="99"><feFlood x="@" width="9" height="9"/></filter><rect width="9" height="9" filter="url(#f)"/>""",
        ),
        LengthAttribute("textLength", """<text textLength="@" y="9">ab</text>"""),
        LengthAttribute("font-size", """<text font-size="@" y="9">ab</text>"""),
        LengthAttribute("letter-spacing", """<text letter-spacing="@" y="9">ab</text>"""),
        LengthAttribute("stroke-width", """<path d="M0 0h9" stroke="red" stroke-width="@"/>"""),
        LengthAttribute("stroke-dasharray", """<path d="M0 0h9" stroke="red" stroke-dasharray="5,@"/>"""),
        LengthAttribute("stroke-dashoffset", """<path d="M0 0h9" stroke="red" stroke-dasharray="5" stroke-dashoffset="@"/>"""),
        LengthAttribute("style stroke-width", """<path d="M0 0h9" stroke="red" style="stroke-width:@"/>"""),
    )

private const val PAINTED = """<rect width="9" height="9" fill="url(#g)"/>"""

private suspend fun parsed(
    body: String,
    value: String,
): ParseResult =
    VektorParser.parse(
        """<svg viewBox="0 0 $VIEWPORT_WIDTH $VIEWPORT_HEIGHT"><defs><path id="p" d="M0 0h9v5h-9z"/>""" +
            """<symbol id="s" viewBox="0 0 10 10"><rect width="9" height="9"/></symbol><text id="t">c</text></defs>""" +
            body.replace("@", value) + "</svg>",
    )

private suspend fun messages(
    body: String,
    value: String,
): List<String> = parsed(body, value).issues.map { it.message }

/** What [body] draws, without node ids and with its numbers in hundredths. */
private suspend fun drawing(
    body: String,
    value: String,
): String =
    VektorPipeline
        .renderTree(parsed(body, value).doc)
        .toString()
        .replace(Regex("""NodeId\([^)]*\)"""), "NodeId")
        .replace(Regex("""-?\d+(\.\d+)?([eE]-?\d+)?""")) { "${(it.value.toDouble() * 100).roundToInt()}" }
