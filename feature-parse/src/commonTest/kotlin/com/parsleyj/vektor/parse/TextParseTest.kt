package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * `<text>` + `<tspan>` parse into [SvgText] runs; the font
 * properties land on both attribute surfaces; whitespace collapses
 * per the SVG default.
 */
class TextParseTest {
    @Test
    public fun `empty family lists inherit and nonempty declarations survive`() =
        runTest {
            for (case in listOf(
                ", ," to null,
                "'', '   ', &quot;&quot;" to null,
                "', '" to "', '",
                "'', serif" to "'', serif",
            )) {
                val raw = case.first
                val declared = case.second
                val doc =
                    VektorParser
                        .parse(
                            xml = """<svg font-family="monospace"><text font-family="$raw">Hi</text></svg>""",
                        ).doc
                assertEquals(
                    expected = declared,
                    actual = assertIs<SvgText>(value = doc.root.children.single()).style.fontFamily,
                    message = raw,
                )
            }
        }

    /** @covers SVG11.10.10.01, SVG11.10.10.02 */
    @Test
    fun `text parses position font properties and content`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="10" y="20" font-family="Arial, sans-serif" font-size="24"
               font-weight="bold" font-style="italic" text-anchor="middle">Hi</text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 10f, actual = t.x)
            assertEquals(expected = 20f, actual = t.y)
            assertEquals(expected = "Arial, sans-serif", actual = t.style.fontFamily, message = "declared list kept")
            assertEquals(expected = 24f, actual = t.style.fontSize)
            assertEquals(expected = 700, actual = t.style.fontWeight)
            assertEquals(expected = FontStyle.ITALIC, actual = t.style.fontStyle)
            assertEquals(expected = TextAnchor.MIDDLE, actual = t.style.textAnchor)
            assertEquals(expected = "Hi", actual = assertIs<SvgTextRun.Text>(value = t.runs.single()).content)
        }

    @Test
    fun `tspans nest with pen controls and style layers`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0">a<tspan dx="2" dy="3" fill="green">b<tspan x="50">c</tspan></tspan>d</text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 3, actual = t.runs.size)
            assertEquals(expected = "a", actual = assertIs<SvgTextRun.Text>(value = t.runs[0]).content)
            val span = assertIs<SvgTextRun.Tspan>(value = t.runs[1])
            assertEquals(expected = 2f, actual = span.dx)
            assertEquals(expected = 3f, actual = span.dy)
            assertNull(actual = span.x)
            assertEquals(expected = "b", actual = assertIs<SvgTextRun.Text>(value = span.runs[0]).content)
            val inner = assertIs<SvgTextRun.Tspan>(value = span.runs[1])
            assertEquals(expected = 50f, actual = inner.x.let { checkNotNull(value = it) })
            assertEquals(expected = "d", actual = assertIs<SvgTextRun.Text>(value = t.runs[2]).content)
        }

    @Test
    fun `coordinate lists keep the first value`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text x="10 20 30" y="5,6">abc</text></svg>""")
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 10f, actual = t.x)
            assertEquals(expected = 5f, actual = t.y)
        }

    @Test
    fun `whitespace collapses per the SVG default`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = "<svg><text x=\"0\" y=\"0\">\n   Hello\n   <tspan>world</tspan>\n</text></svg>",
                )
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 2, actual = t.runs.size, message = "the trailing whitespace-only run is dropped")
            // Leading whitespace of the element trims; the internal run of
            // spaces (newline + indentation) folds to one separator space.
            assertEquals(expected = "Hello ", actual = assertIs<SvgTextRun.Text>(value = t.runs[0]).content)
            assertEquals(
                expected = "world",
                actual =
                    assertIs<SvgTextRun.Text>(
                        value = assertIs<SvgTextRun.Tspan>(value = t.runs[1]).runs.single(),
                    ).content,
            )
        }

    @Test
    fun `font-size keywords and units resolve to user units`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text x="0" y="0" font-size="12pt">a</text></svg>""")
            val t =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 16f,
                actual = t.style.fontSize.let { checkNotNull(value = it) },
                absoluteTolerance = 1e-3f,
            )
        }

    @Test
    fun `white space collapses across the runs as in one string`() =
        runTest {
            for (case in COLLAPSED) {
                assertEquals(
                    expected = case.value,
                    actual = outline(runs = textOf(body = case.key).runs),
                    message = case.key,
                )
            }
        }

    @Test
    fun `xml space preserve keeps each space of its own character data`() =
        runTest {
            for (case in PRESERVED) {
                assertEquals(
                    expected = case.value,
                    actual = outline(runs = textIn(document = case.key).runs),
                    message = case.key,
                )
            }
        }

    @Test
    fun `a text reads back the same after writing`() =
        runTest {
            for (document in COLLAPSED.keys.map(transform = ::documentWith) + PRESERVED.keys) {
                val first = VektorParser.parse(xml = document).doc
                val again = VektorParser.parse(xml = writeSvg(doc = first).svg).doc

                assertEquals(expected = first.structure(), actual = again.structure(), message = document)
            }
        }

    @Test
    fun `a rotation that is not a number is reported`() =
        runTest {
            val messages =
                mapOf(
                    "abc" to listOf(element = "could not parse rotate=\"abc\"; using the first 0 value(s)"),
                    "10 abc 20" to listOf(element = "could not parse rotate=\"10 abc 20\"; using the first 1 value(s)"),
                    "10 20" to emptyList(),
                )
            for (case in messages) {
                val onText = VektorParser.parse(xml = """<svg><text rotate="${case.key}">ab</text></svg>""")
                val onTspan =
                    VektorParser.parse(
                        xml = """<svg><text><tspan rotate="${case.key}">ab</tspan></text></svg>""",
                    )

                assertEquals(
                    expected = case.value,
                    actual = onText.issues.map { it.message },
                    message = "text ${case.key}",
                )
                assertEquals(
                    expected = case.value,
                    actual = onTspan.issues.map { it.message },
                    message = "tspan ${case.key}",
                )
            }
        }

    @Test
    fun `the numbers before an unreadable rotation still turn the letters`() =
        runTest {
            val text =
                VektorParser
                    .parse(xml = """<svg><text rotate="10 abc 20">ab</text></svg>""")
                    .doc.root.children
                    .single()

            assertEquals(expected = listOf(element = 10f), actual = assertIs<SvgText>(value = text).rotate)
        }
}

/** The content of a `<text>`, and its runs with one kind of bracket for each kind of element. */
private val COLLAPSED: Map<String, String> =
    mapOf(
        "<tspan>Hello</tspan> <tspan>world</tspan>" to "[Hello] [world]",
        "<tspan>Hello</tspan>\n<tspan>world</tspan>" to "[Hello] [world]",
        "Hello\nworld" to "Hello world",
        "<tspan>Hello </tspan> <tspan> world</tspan>" to "[Hello ][world]",
        " <tspan>\n Hello </tspan>\t<tspan> world </tspan> " to "[Hello ][world]",
        " <a href=\"#x\"> Hello </a> <a href=\"#x\"> world </a> " to "<Hello ><world>",
        " <textPath href=\"#p\"> Hello <tspan> world </tspan> </textPath> " to "(Hello [world])",
        "Hello <tspan> </tspan> world" to "Hello []world",
        "Hello<tspan> </tspan>world" to "Hello[ ]world",
        "Hello <title>said</title> world" to "Hello world",
        "Hello<!-- a --> <!-- b -->world" to "Hello world",
        "Hello <tref href=\"#t\"/> world " to "Hello {t} world",
        "<tspan>\u00a0Hello\u00a0</tspan>\u00a0<tspan>world</tspan>" to "[\u00a0Hello\u00a0]\u00a0[world]",
        " \n " to "",
        "First <tspan display=\"none\"> x </tspan> Second" to "First [x ]Second",
        "<a href=\"#t\" style=\"display:none\">x</a> First" to "<x>First",
        "First <tspan display=\"none\">x</tspan>" to "First[x]",
        "<tspan display=\"none\">x </tspan>" to "[x ]",
        "First <textPath href=\"#p\" display=\"none\"> x </textPath> Second" to "First (x )Second",
        "<textPath href=\"#p\" display=\"none\">x</textPath> First" to "(x)First",
        "First <textPath href=\"#p\" display=\"none\">x</textPath>" to "First(x)",
        "First <tref href=\"#t\" display=\"none\"/> Second" to "First {t}Second",
        "<tref href=\"#t\" display=\"none\"/> First" to "{t}First",
        "First <tref href=\"#t\" display=\"none\"/>" to "First{t}",
    )

/** A document, and the runs of its text as in [COLLAPSED]. */
private val PRESERVED: Map<String, String> =
    mapOf(
        """<svg><text><tspan xml:space="preserve">  ab</tspan></text></svg>""" to "[  ab]",
        """<svg><text>x<tspan xml:space="preserve">  ab  </tspan>y</text></svg>""" to "x[  ab  ]y",
        """<svg><text>x <tspan xml:space="preserve">  ab  </tspan> y </text></svg>""" to "x [  ab  ] y",
        """<svg><text xml:space="preserve"><tspan xml:space="default">  ab  </tspan>y</text></svg>""" to "[ab ]y",
        """<svg><text xml:space="preserve">x  <tspan xml:space="default">  a  b  </tspan>  y</text></svg>""" to
            "x  [ a b ]  y",
        "<svg><text xml:space=\"preserve\"> a\n\tb </text></svg>" to " a  b ",
        """<svg xml:space="preserve"><g><text> <a href="#x"> a</a> </text></g></svg>""" to " < a> ",
        """<svg xml:space="preserve"><g xml:space="default"><text> a  b </text></g></svg>""" to "a b",
        """<svg><text>a<tspan xml:space="preserve"> </tspan></text></svg>""" to "a[ ]",
        """<svg><text xml:space="other"> a  b </text></svg>""" to "a b",
    )

private fun documentWith(body: String): String =
    """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><text>$body</text></svg>"""

private suspend fun textOf(body: String): SvgText = textIn(document = documentWith(body = body))

private suspend fun textIn(document: String): SvgText {
    val nodes = mutableListOf<SvgNode>()
    VektorParser.parse(xml = document).doc.walk { nodes += it }
    return nodes.filterIsInstance<SvgText>().single()
}

private fun outline(runs: List<SvgTextRun>): String =
    runs.joinToString(separator = "") { run ->
        when (run) {
            is SvgTextRun.Text -> {
                run.content
            }

            is SvgTextRun.Tspan -> {
                if (run.href == null) {
                    "[${outline(runs = run.runs)}]"
                } else {
                    "<${outline(runs = run.runs)}>"
                }
            }

            is SvgTextRun.Tref -> {
                "{${run.href}}"
            }

            is SvgTextRun.TextPath -> {
                "(${outline(runs = run.runs)})"
            }
        }
    }
