package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.parse.ParseResult
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** The unit of a coordinate: which ones every attribute takes, and what the others say. */
class CoordinateUnitsTest {
    @Test
    fun `every length of the table changes the drawing`() =
        runTest {
            val unseen =
                (POSITIONS + LENGTHS).filter {
                    drawing(body = it.body, value = "96") ==
                        drawing(body = it.body, value = "48")
                }

            assertEquals(expected = emptyList(), actual = unseen.map { it.attribute })
        }

    /** @covers SVG11.7.10.03 */
    @Test
    fun `every length takes every unit of a fixed size in lower and upper case`() =
        runTest {
            val wrong =
                (POSITIONS + LENGTHS).flatMap { length ->
                    val expected = drawing(body = length.body, value = "96")
                    ONE_INCH
                        .filter {
                            drawing(
                                body = length.body,
                                value = it,
                            ) != expected
                        }.map { "${length.attribute}=$it" }
                }

            assertEquals(expected = emptyList(), actual = wrong)
        }

    @Test
    fun `a unit of a fixed size gives no issue`() =
        runTest {
            val reported =
                (POSITIONS + LENGTHS).flatMap { length ->
                    ONE_INCH
                        .filter {
                            messages(
                                body = length.body,
                                value = it,
                            ).isNotEmpty()
                        }.map { "${length.attribute}=$it" }
                }

            assertEquals(expected = emptyList(), actual = reported)
        }

    @Test
    fun `a space before the unit makes the value unreadable with one warning`() =
        runTest {
            val wrong = (POSITIONS + LENGTHS).filter { messages(body = it.body, value = "1 in").distinct().size != 1 }

            assertEquals(expected = emptyList(), actual = wrong.map { it.attribute })
        }

    @Test
    fun `percentages follow the viewport`() =
        runTest {
            val wrong =
                POSITIONS.filter {
                    drawing(body = it.body, value = "50%") !=
                        drawing(body = it.body, value = "${it.viewportLength / 2}")
                }

            assertEquals(expected = emptyList(), actual = wrong.map { it.attribute })
        }

    @Test
    fun `a list keeps what stands before an unreadable position and says so`() =
        runTest {
            assertEquals(
                expected = drawing(body = LETTERS, value = "5 10"),
                actual = drawing(body = LETTERS, value = "5 10 abc 20"),
            )
            assertEquals(
                expected = listOf(element = "could not parse x=\"5 10 abc 20\"; using the first 2 value(s)"),
                actual = messages(body = LETTERS, value = "5 10 abc 20"),
            )
        }

    @Test
    fun `a percentage without a viewport is reported`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect x="50%" width="9" height="9"/></svg>""")

            assertEquals(
                expected =
                    listOf(
                        element = "x=\"50%\" needs a viewport size, which the document does not give; treating as unset",
                    ),
                actual = result.issues.map { it.message },
            )
        }

    @Test
    fun `a value too large in user units stays unreadable`() =
        runTest {
            val wrong = (POSITIONS + LENGTHS).filter { messages(body = it.body, value = "1e38in").distinct().size != 1 }

            assertEquals(expected = emptyList(), actual = wrong.map { it.attribute })
        }

    @Test
    fun `a coordinate in a style sheet takes the same units`() =
        runTest {
            val body = """<style>.a{x:@}</style><rect class="a" width="9" height="9"/>"""
            val expected = drawing(body = """<rect x="@" width="9" height="9"/>""", value = "96")

            assertEquals(
                expected = emptyList(),
                actual =
                    ONE_INCH.filter {
                        expected !in
                            drawing(body = body, value = it)
                    },
            )
        }

    @Test
    fun `the size of the document keeps its unit`() =
        runTest {
            val root = VektorParser.parse(xml = """<svg width="10mm" height="1IN"/>""").doc.root

            assertEquals(
                expected = listOf(Length(value = 10f, unit = LengthUnit.MM), Length(value = 1f, unit = LengthUnit.IN)),
                actual = listOf(root.width, root.height),
            )
        }

    @Test
    fun `the miter limit is a number without a unit`() =
        runTest {
            val body = """<path d="M0 0h9" stroke="red" stroke-miterlimit="@"/>"""

            assertEquals(expected = 1, actual = messages(body = body, value = "9px").distinct().size)
            assertEquals(expected = emptyList(), actual = messages(body = body, value = "9"))
        }
}

internal class LengthAttribute(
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
internal val POSITIONS =
    listOf(
        LengthAttribute(
            attribute = "rect x",
            body = """<rect x="@" width="9" height="9"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "rect y",
            body = """<rect y="@" width="9" height="9"/>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "rect width",
            body = """<rect width="@" height="9"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "rect rx",
            body = """<rect rx="@" width="300" height="300"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(attribute = "circle cx", body = """<circle cx="@" r="9"/>""", viewportLength = VIEWPORT_WIDTH),
        LengthAttribute(
            attribute = "ellipse ry",
            body = """<ellipse rx="9" ry="@"/>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "line x2",
            body = """<line x2="@" y2="9" stroke="red"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(attribute = "use x", body = """<use x="@" href="#p"/>""", viewportLength = VIEWPORT_WIDTH),
        LengthAttribute(attribute = "use y", body = """<use y="@" href="#p"/>""", viewportLength = VIEWPORT_HEIGHT),
        LengthAttribute(
            attribute = "use width",
            body = """<use width="@" height="50" href="#s"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "use height",
            body = """<use width="50" height="@" href="#s"/>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "image x",
            body = """<image x="@" width="9" height="9" href="$PICTURE"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "image y",
            body = """<image y="@" width="9" height="9" href="$PICTURE"/>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "image width",
            body = """<image width="@" height="9" href="$PICTURE"/>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "image height",
            body = """<image width="9" height="@" href="$PICTURE"/>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "text x",
            body = """<text x="@" y="9">ab</text>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "text y",
            body = """<text x="9" y="@">ab</text>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "tspan x",
            body = """<text>a<tspan x="@" y="9">b</tspan></text>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "tspan dx",
            body = """<text>a<tspan dx="@">b</tspan></text>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
        LengthAttribute(
            attribute = "tspan dy",
            body = """<text>a<tspan dy="@">b</tspan></text>""",
            viewportLength = VIEWPORT_HEIGHT,
        ),
        LengthAttribute(
            attribute = "tref x",
            body = """<text>a<tref x="@" href="#t"/></text>""",
            viewportLength = VIEWPORT_WIDTH,
        ),
    )

/** Lengths that have no percentage here, or one that is measured while drawing. */
internal val LENGTHS =
    listOf(
        LengthAttribute(
            attribute = "nested svg x",
            body = """<svg x="@" width="50" height="50"><rect width="9" height="9"/></svg>""",
        ),
        LengthAttribute(
            attribute = "nested svg width",
            body = """<svg width="@" height="50"><rect width="9" height="9"/></svg>""",
        ),
        LengthAttribute(
            attribute = "radialGradient r",
            body = """<radialGradient id="g" gradientUnits="userSpaceOnUse" r="@"><stop stop-color="red"/><stop offset="1"/></radialGradient>$PAINTED""",
        ),
        LengthAttribute(
            attribute = "pattern width",
            body = """<pattern id="g" patternUnits="userSpaceOnUse" width="@" height="9"><rect width="5" height="5"/></pattern>$PAINTED""",
        ),
        LengthAttribute(
            attribute = "marker markerWidth",
            body = """<marker id="m" markerWidth="@" viewBox="0 0 9 9"><rect width="5" height="5"/></marker><path d="M0 0h9" stroke="red" marker-end="url(#m)"/>""",
        ),
        LengthAttribute(
            attribute = "mask width",
            body = """<mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="@" height="99"><rect width="5" height="5"/></mask><rect width="9" height="9" mask="url(#m)"/>""",
        ),
        LengthAttribute(
            attribute = "filter width",
            body = """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="@" height="99"><feOffset dx="1"/></filter><rect width="9" height="9" filter="url(#f)"/>""",
        ),
        LengthAttribute(
            attribute = "feFlood x",
            body = """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="99" height="99"><feFlood x="@" width="9" height="9"/></filter><rect width="9" height="9" filter="url(#f)"/>""",
        ),
        LengthAttribute(attribute = "textLength", body = """<text textLength="@" y="9">ab</text>"""),
        LengthAttribute(attribute = "font-size", body = """<text font-size="@" y="9">ab</text>"""),
        LengthAttribute(
            attribute = "transform-origin",
            body = """<rect width="9" height="9" transform="rotate(45)" transform-origin="@ 5"/>""",
        ),
        LengthAttribute(attribute = "letter-spacing", body = """<text letter-spacing="@" y="9">ab</text>"""),
        LengthAttribute(attribute = "stroke-width", body = """<path d="M0 0h9" stroke="red" stroke-width="@"/>"""),
        LengthAttribute(
            attribute = "stroke-dasharray",
            body = """<path d="M0 0h9" stroke="red" stroke-dasharray="5,@"/>""",
        ),
        LengthAttribute(
            attribute = "stroke-dashoffset",
            body = """<path d="M0 0h9" stroke="red" stroke-dasharray="5" stroke-dashoffset="@"/>""",
        ),
        LengthAttribute(
            attribute = "style stroke-width",
            body = """<path d="M0 0h9" stroke="red" style="stroke-width:@"/>""",
        ),
    )

private const val PAINTED = """<rect width="9" height="9" fill="url(#g)"/>"""

private suspend fun parsed(
    body: String,
    value: String,
    css: CssPolicy = CssPolicy.Inline,
): ParseResult =
    VektorParser.parse(
        xml =
            """<svg viewBox="0 0 $VIEWPORT_WIDTH $VIEWPORT_HEIGHT"><defs><path id="p" d="M0 0h9v5h-9z"/>""" +
                """<symbol id="s" viewBox="0 0 10 10"><rect width="9" height="9"/></symbol><text id="t">c</text></defs>""" +
                body.replace(oldValue = "@", newValue = value) + "</svg>",
        css = css,
    )

internal suspend fun messages(
    body: String,
    value: String,
): List<String> = parsed(body = body, value = value).issues.map { it.message }

/** What [body] draws, as [roundedDrawing]. */
internal suspend fun drawing(
    body: String,
    value: String,
    css: CssPolicy = CssPolicy.Inline,
): String = parsed(body = body, value = value, css = css).doc.roundedDrawing()

/** What this document draws, without node ids and with its numbers in hundredths. */
internal fun SvgDocument.roundedDrawing(): String =
    ProjectAssembly
        .pipeline()
        .renderTree(document = this)
        .toString()
        .replace(regex = Regex(pattern = """NodeId\([^)]*\)"""), replacement = "NodeId")
        .replace(
            regex = Regex(pattern = """-?\d+(\.\d+)?([eE]-?\d+)?"""),
        ) { "${(it.value.toDouble() * 100).roundToInt()}" }
