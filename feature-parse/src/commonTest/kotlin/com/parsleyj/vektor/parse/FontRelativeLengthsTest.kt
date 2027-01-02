package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** `em`, `ex` and percentages of the font size: whose font size they are measured with. */
class FontRelativeLengthsTest {
    /** @covers SVG11.7.10.04 */
    @Test
    fun `every length is measured with the font size of its element`() =
        runTest {
            val wrong =
                (POSITIONS + LENGTHS).flatMap { length ->
                    val body = """<g font-size="20">${length.body}</g>"""
                    listOf("2em", "4ex", "2EM")
                        .filter {
                            drawing(body = body, value = it) !=
                                drawing(body = body, value = "40")
                        }.map { "${length.attribute}=$it" }
                }

            assertEquals(expected = emptyList(), actual = wrong)
        }

    @Test
    fun `font-relative lengths give no issue`() =
        runTest {
            val reported = (POSITIONS + LENGTHS).filter { messages(body = it.body, value = "2em").isNotEmpty() }

            assertEquals(expected = emptyList(), actual = reported.map { it.attribute })
        }

    @Test
    fun `the font size of an element can stand in many places`() =
        runTest {
            val wrong = SIZE_20_PLACES.filter { drawing(body = it, value = "2em") != drawing(body = it, value = "40") }

            assertEquals(expected = emptyList(), actual = wrong)
        }

    @Test
    fun `without style sheets attributes still set the font size`() =
        runTest {
            val body = """<g style="font-size:20px"><rect x="@" width="9" height="9"/></g>"""

            assertEquals(
                expected = drawing(body = body, value = "40", css = CssPolicy.None),
                actual = drawing(body = body, value = "2em", css = CssPolicy.None),
            )
        }

    @Test
    fun `a relative font size is measured with the font size of the parent`() =
        runTest {
            val sizes =
                mapOf(
                    "2em" to "60px",
                    "4ex" to "60px",
                    "200%" to "60px",
                    "larger" to "36px",
                    "smaller" to "25px",
                )
            val inAttribute = """<g font-size="30"><text font-size="@" y="9">ab</text></g>"""
            val inRule = """<style>.b{font-size:@}</style><g font-size="30"><g class="b"><text y="9">ab</text></g></g>"""

            for (body in listOf(inAttribute, inRule)) {
                assertEquals(
                    expected = emptyList(),
                    actual =
                        sizes
                            .filter {
                                drawing(body = body, value = it.key) !=
                                    drawing(body = body, value = it.value)
                            }.keys
                            .toList(),
                    message = body,
                )
            }
        }

    @Test
    fun `rules take font-relative lengths`() =
        runTest {
            for (declaration in listOf(
                "stroke-width:@",
                "stroke-dasharray:@ 5",
                "x:@",
                "rx:@",
                "filter:blur(@)",
                "filter:drop-shadow(@ @ red)",
            )) {
                val body = """<style>.a{font-size:20px;$declaration}</style><rect class="a" width="9" height="9" stroke="red"/>"""

                assertEquals(
                    expected = drawing(body = body, value = "40px"),
                    actual = drawing(body = body, value = "2em"),
                    message = declaration,
                )
                assertEquals(
                    expected = emptyList(),
                    actual = messages(body = body, value = "2em"),
                    message = declaration,
                )
            }
        }

    @Test
    fun `lines of text stand apart by the font size of the text`() =
        runTest {
            val lines = """<text font-size="12" y="9">a<tspan x="0" dy="@">b</tspan><tspan x="0" dy="@">c</tspan></text>"""

            assertEquals(
                expected = drawing(body = lines, value = "15"),
                actual = drawing(body = lines, value = "1.25em"),
            )
        }

    @Test
    fun `a length too large with the font size of its element is unreadable`() =
        runTest {
            val body = """<g font-size="1e30"><rect x="@" width="9" height="9"/></g>"""

            assertEquals(
                expected = listOf(element = "could not parse x=\"1e20em\"; treating as unset"),
                actual = messages(body = body, value = "1e20em"),
            )
        }

    @Test
    fun `the size of the document stays font-relative`() =
        runTest {
            val root = VektorParser.parse(xml = """<svg width="1em" height="2ex" font-size="20"/>""").doc.root

            assertEquals(
                expected = listOf(Length(value = 1f, unit = LengthUnit.EM), Length(value = 2f, unit = LengthUnit.EX)),
                actual = listOf(root.width, root.height),
            )
        }

    @Test
    fun `percentages measure a font-relative document size with the font size of the root`() =
        runTest {
            val sizes = listOf("""font-size="20"""", """style="font-size:20px"""", """class="late"""")

            for (size in sizes) {
                val content = """<rect x="50%" width="9" height="9"/><style>.late{font-size:20px}</style>"""
                val root = VektorParser.parse(xml = """<svg width="10em" height="5em" $size>$content</svg>""").doc.root

                assertEquals(
                    expected = 100f,
                    actual = assertIs<SvgRect>(value = root.children.first()).x,
                    message = size,
                )
            }
        }
}

/** The same `<tspan>` with a font size of 20, set in every place where one can be set. */
private val SIZE_20_PLACES =
    listOf(
        """<text y="9">a<tspan font-size="20" dy="@">b</tspan></text>""",
        """<text y="9">a<tspan font-size="9" style="font-size:20px" dy="@">b</tspan></text>""",
        """<text y="9" style="font-size:9px;font-size:20px;font-size:x">a<tspan dy="@">b</tspan></text>""",
        """<text y="9" font-size="20">a<tspan font-size="inherit" dy="@">b</tspan></text>""",
        """<text y="9" font-size="10">a<tspan font-size="2em" dy="@">b</tspan></text>""",
        """<text y="9" font-size="40">a<tspan font-size="50%" dy="@">b</tspan></text>""",
        """<g font-size="20"><g><a><text y="9">a<tspan dy="@">b</tspan></text></a></g></g>""",
        """<style>tspan{font-size:20px}</style><text y="9" font-size="9">a<tspan font-size="8" dy="@">b</tspan></text>""",
        """<style>g .t{font-size:20px} .t{font-size:9px}</style><g><text y="9" class="t">a<tspan dy="@">b</tspan></text></g>""",
        """<style>.t{font-size:20px!important}</style><text y="9" class="t" style="font-size:9px">a<tspan dy="@">b</tspan></text>""",
        """<text y="9" class="t">a<tspan dy="@">b</tspan></text><style>.t{font-size:20px}</style>""",
        """<g class="t"><rect x="@" width="9" height="9"/></g><style>.t{font-size:20px}</style>""",
        """<style>svg{font-size:20px}</style><rect x="@" width="9" height="9"/>""",
    )
