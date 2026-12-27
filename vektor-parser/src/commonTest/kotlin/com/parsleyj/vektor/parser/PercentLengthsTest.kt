package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SHAPE = """<rect class="a" id="r" x="1" width="9" height="9" stroke="red"/>"""

/** Where a [shape][SHAPE] can stand, with the viewport of 80 by 60 around it, whose normalized diagonal is 70.71. */
private val PLACES: List<String> =
    listOf(
        """<svg viewBox="0 0 80 60">$SHAPE</svg>""",
        """<svg width="80" height="60">$SHAPE</svg>""",
        """<svg viewBox="0 0 400 300"><svg width="80" height="60">$SHAPE</svg></svg>""",
        """<svg viewBox="0 0 400 300"><svg width="50%" height="9" viewBox="0 0 80 60"><g>$SHAPE</g></svg></svg>""",
        """<svg viewBox="0 0 400 300"><symbol id="s" viewBox="0 0 80 60">$SHAPE</symbol><use href="#s" width="99" height="99"/></svg>""",
    )

/** Percentages of the viewport in places other than the coordinate attributes. */
class PercentLengthsTest {
    @Test
    fun `geometry in CSS measures the viewport around the element`() =
        runTest {
            val inPercent = "x:50%;y:50%;width:25%;height:25%;rx:5%;ry:10%"
            val inNumbers = "x:40;y:30;width:20;height:15;rx:4;ry:6"

            assertEquals(emptyList(), PLACES.filter { styled(it, inPercent) != styled(it, inNumbers) })
        }

    @Test
    fun `a radius in CSS measures the diagonal of the viewport`() =
        runTest {
            val circle = """<svg viewBox="0 0 70 10"><circle class="a" r="1"/></svg>"""

            assertEquals(styled(circle, "cx:10%;cy:10%;r:10%"), styled(circle, "cx:7;cy:1;r:5"))
        }

    /** @covers SVG11.7.10.07 */
    @Test
    fun `stroke lengths measure the diagonal of the viewport`() =
        runTest {
            val place = """<svg viewBox="0 0 70 10">$SHAPE</svg>"""
            val inPercent = "stroke-width:10%;stroke-dasharray:20% 2;stroke-dashoffset:-10%"
            val inNumbers = "stroke-width:5;stroke-dasharray:10 2;stroke-dashoffset:-5"

            assertEquals(styled(place, inNumbers), styled(place, inPercent))
            assertEquals(inline(place, inNumbers), inline(place, inPercent))
            assertEquals(
                drawingOf(place.replace("stroke=", """stroke-width="5" stroke=""")),
                drawingOf(place.replace("stroke=", """stroke-width="10%" stroke=""")),
            )
        }

    @Test
    fun `one rule measures each element with its own viewport`() =
        runTest {
            val body = """<svg viewBox="0 0 400 300">$SHAPE<svg width="80" height="60">$SHAPE</svg></svg>"""

            assertEquals(
                drawingOf(body.replaceFirst("""x="1"""", """x="200"""").replace("""x="1"""", """x="40"""")),
                styled(body, "x:50%"),
            )
        }

    @Test
    fun `coordinates in a symbol measure its viewBox`() =
        runTest {
            val place = PLACES.last()

            assertEquals(
                drawingOf(place.replace("""x="1"""", """x="40" y="30"""")),
                drawingOf(place.replace("""x="1"""", """x="50%" y="50%"""")),
            )
        }

    @Test
    fun `an unreadable declaration leaves the one before it in force`() =
        runTest {
            assertEquals(emptyList(), PLACES.filter { styled(it, "x:1in;x:10 mm") != styled(it, "x:96") })
        }

    @Test
    fun `a nested svg in percent draws and warns when nothing gives a size`() =
        runTest {
            for (attribute in listOf("x", "y", "width", "height")) {
                val result = VektorParser.parse("""<svg><svg $attribute="50%">$SHAPE</svg></svg>""")

                assertEquals(drawingOf("<svg><svg>$SHAPE</svg></svg>"), result.doc.roundedDrawing(), attribute)
                assertEquals(
                    listOf("""$attribute="50%" needs a viewport size, which the document does not give; treating as unset"""),
                    result.issues.map { it.message },
                )
            }
        }

    @Test
    fun `a nested svg draws when only one of its sides is known`() =
        runTest {
            for (size in listOf("""width="50%" height="9"""", """width="9" height="50%"""", """width="9"""", """height="9"""")) {
                assertEquals(drawingOf("<svg><svg>$SHAPE</svg></svg>"), drawingOf("<svg><svg $size>$SHAPE</svg></svg>"), size)
            }
            assertEquals(drawingOf("<svg/>"), drawingOf("""<svg><svg width="0" height="50%">$SHAPE</svg></svg>"""))
        }

    @Test
    fun `a negative size in CSS is invalid so the attribute counts`() =
        runTest {
            val shapes =
                listOf(
                    """<rect class="a" width="9" height="8" rx="2" ry="1"/>""" to "width:-5%;height:-1px;rx:-5%;ry:-1",
                    """<circle class="a" r="9"/>""" to "r:-20%",
                    """<ellipse class="a" rx="9" ry="8"/>""" to "rx:-1;ry:-5%",
                    """<line class="a" x2="9" stroke="red" stroke-width="3"/>""" to "stroke-width:-10%",
                )
            for (shape in shapes) {
                val body = """<svg viewBox="0 0 70 10">${shape.first}</svg>"""
                assertEquals(drawingOf(body), styled(body, shape.second), shape.second)
                assertEquals(drawingOf(body), inline(body, shape.second), shape.second)
            }
        }
}

private suspend fun styled(
    body: String,
    declarations: String,
): String = drawingOf(body.replaceFirst(">", "><style>.a{$declarations}</style>"))

private suspend fun inline(
    body: String,
    declarations: String,
): String = drawingOf(body.replace("""class="a"""", """style="$declarations""""))

private suspend fun drawingOf(svg: String): String = VektorParser.parse(svg).doc.roundedDrawing()
