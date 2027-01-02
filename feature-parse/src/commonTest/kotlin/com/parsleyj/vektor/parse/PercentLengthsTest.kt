package com.parsleyj.vektor.parse

import com.parsleyj.vektor.parse.VektorParser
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

            assertEquals(
                expected = emptyList(),
                actual =
                    PLACES.filter {
                        styled(body = it, declarations = inPercent) !=
                            styled(body = it, declarations = inNumbers)
                    },
            )
        }

    @Test
    fun `a radius in CSS measures the diagonal of the viewport`() =
        runTest {
            val circle = """<svg viewBox="0 0 70 10"><circle class="a" r="1"/></svg>"""

            assertEquals(
                expected = styled(body = circle, declarations = "cx:10%;cy:10%;r:10%"),
                actual = styled(body = circle, declarations = "cx:7;cy:1;r:5"),
            )
        }

    /** @covers SVG11.7.10.07 */
    @Test
    fun `stroke lengths measure the diagonal of the viewport`() =
        runTest {
            val place = """<svg viewBox="0 0 70 10">$SHAPE</svg>"""
            val inPercent = "stroke-width:10%;stroke-dasharray:20% 2;stroke-dashoffset:-10%"
            val inNumbers = "stroke-width:5;stroke-dasharray:10 2;stroke-dashoffset:-5"

            assertEquals(
                expected = styled(body = place, declarations = inNumbers),
                actual = styled(body = place, declarations = inPercent),
            )
            assertEquals(
                expected = inline(body = place, declarations = inNumbers),
                actual = inline(body = place, declarations = inPercent),
            )
            assertEquals(
                expected =
                    drawingOf(
                        svg = place.replace(oldValue = "stroke=", newValue = """stroke-width="5" stroke="""),
                    ),
                actual =
                    drawingOf(
                        svg = place.replace(oldValue = "stroke=", newValue = """stroke-width="10%" stroke="""),
                    ),
            )
        }

    @Test
    fun `one rule measures each element with its own viewport`() =
        runTest {
            val body = """<svg viewBox="0 0 400 300">$SHAPE<svg width="80" height="60">$SHAPE</svg></svg>"""

            assertEquals(
                expected =
                    drawingOf(
                        svg =
                            body
                                .replaceFirst(
                                    oldValue = """x="1"""",
                                    newValue = """x="200"""",
                                ).replace(oldValue = """x="1"""", newValue = """x="40""""),
                    ),
                actual = styled(body = body, declarations = "x:50%"),
            )
        }

    @Test
    fun `coordinates in a symbol measure its viewBox`() =
        runTest {
            val place = PLACES.last()

            assertEquals(
                expected = drawingOf(svg = place.replace(oldValue = """x="1"""", newValue = """x="40" y="30"""")),
                actual = drawingOf(svg = place.replace(oldValue = """x="1"""", newValue = """x="50%" y="50%"""")),
            )
        }

    @Test
    fun `an unreadable declaration leaves the one before it in force`() =
        runTest {
            assertEquals(
                expected = emptyList(),
                actual =
                    PLACES.filter {
                        styled(body = it, declarations = "x:1in;x:10 mm") !=
                            styled(body = it, declarations = "x:96")
                    },
            )
        }

    @Test
    fun `a nested svg in percent draws and warns when nothing gives a size`() =
        runTest {
            for (attribute in listOf("x", "y", "width", "height")) {
                val result = VektorParser.parse(xml = """<svg><svg $attribute="50%">$SHAPE</svg></svg>""")

                assertEquals(
                    expected = drawingOf(svg = "<svg><svg>$SHAPE</svg></svg>"),
                    actual = result.doc.roundedDrawing(),
                    message = attribute,
                )
                assertEquals(
                    expected =
                        listOf(
                            element = """$attribute="50%" needs a viewport size, which the document does not give; treating as unset""",
                        ),
                    actual = result.issues.map { it.message },
                )
            }
        }

    @Test
    fun `a nested svg draws when only one of its sides is known`() =
        runTest {
            for (size in listOf(
                """width="50%" height="9"""",
                """width="9" height="50%"""",
                """width="9"""",
                """height="9"""",
            )) {
                assertEquals(
                    expected = drawingOf(svg = "<svg><svg>$SHAPE</svg></svg>"),
                    actual = drawingOf(svg = "<svg><svg $size>$SHAPE</svg></svg>"),
                    message = size,
                )
            }
            assertEquals(
                expected = drawingOf(svg = "<svg/>"),
                actual = drawingOf(svg = """<svg><svg width="0" height="50%">$SHAPE</svg></svg>"""),
            )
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
                assertEquals(
                    expected = drawingOf(svg = body),
                    actual = styled(body = body, declarations = shape.second),
                    message = shape.second,
                )
                assertEquals(
                    expected = drawingOf(svg = body),
                    actual = inline(body = body, declarations = shape.second),
                    message = shape.second,
                )
            }
        }
}

private suspend fun styled(
    body: String,
    declarations: String,
): String = drawingOf(svg = body.replaceFirst(oldValue = ">", newValue = "><style>.a{$declarations}</style>"))

private suspend fun inline(
    body: String,
    declarations: String,
): String = drawingOf(svg = body.replace(oldValue = """class="a"""", newValue = """style="$declarations""""))

private suspend fun drawingOf(svg: String): String = VektorParser.parse(xml = svg).doc.roundedDrawing()
