package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The `id` and `data-*` of a `<tspan>`: read, written once each, and never found as an element. */
class TspanIdentityTest {
    @Test
    fun `each tspan of a file is one run with its own id and data`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            document(
                                body =
                                    """<text><tspan id="o" data-Kind=" a " x="1">x<tspan id="i">y</tspan><tref href="#m"/>z</tspan>""" +
                                        """<a id="l" data-n="2" href="#x">k</a><tspan>w</tspan></text>""",
                            ),
                    ).doc
            val runs =
                assertIs<SvgText>(
                    value = doc.root.children.single(),
                ).runs.map { assertIs<SvgTextRun.Tspan>(value = it) }

            assertEquals(expected = listOf("o", "l", null), actual = runs.map { it.id })
            assertEquals<List<Map<String, String>>>(
                expected =
                    listOf(
                        mapOf(pair = "Kind" to " a "),
                        mapOf(
                            pair =
                                "n" to "2",
                        ),
                        emptyMap(),
                    ),
                actual = runs.map { it.data },
            )
            val inner = assertIs<SvgTextRun.Tspan>(value = runs.first().runs[1])
            assertEquals(expected = "i", actual = inner.id)
            assertEquals(expected = emptyMap(), actual = inner.data)
        }

    @Test
    fun `the id and data of a tspan are written back once and read back equal`() =
        runTest {
            for (case in WRITTEN) {
                val result = roundTrip(xml = document(body = "<text>${case.key}</text>"))

                assertTrue(
                    actual = "<text>${case.value}</text>" in result.written,
                    message = "${case.key}\n${result.written}",
                )
                assertEquals(
                    expected = result.original.structure(),
                    actual = result.reparsed.structure(),
                    message = case.key,
                )
            }
        }

    @Test
    fun `a tspan keeps its id in the branch that a switch chooses`() =
        runTest {
            val result =
                roundTrip(
                    xml =
                        document(
                            body =
                                """<switch><text systemLanguage="zz"><tspan id="no">a</tspan></text>""" +
                                    """<text><tspan id="yes" data-k="v">b</tspan></text></switch>""",
                        ),
                )

            assertTrue(
                actual = """<text><tspan id="yes" data-k="v">b</tspan></text>""" in result.written,
                message = result.written,
            )
            assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
        }

    @Test
    fun `a property that cannot be written is reported with the id of its tspan`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = document(body = """<text><tspan id="s" clip-path="url(#a b)">a</tspan></text>"""),
                    ).doc
            val message = writeSvg(doc = doc).issues.single().message

            assertTrue(actual = message.startsWith(prefix = """writeSvg: <tspan id="s"> """), message = message)
        }

    @Test
    fun `lookups and edits by id find an element and never a tspan`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            document(
                                body = """<text id="t"><tspan id="s">a</tspan><tspan id="only">b</tspan></text>$RECT""",
                            ),
                    ).doc

            assertIs<SvgText>(value = doc.getElementById(svgId = "t"))
            assertIs<SvgRect>(value = doc.getElementById(svgId = "s"))
            assertEquals(
                expected = "v",
                actual =
                    doc
                        .set(
                            svgId = "s",
                            attr = Attributes.data(name = "k"),
                            value = "v",
                        ).get(svgId = "s", attr = Attributes.data(name = "k")),
            )
            assertNull(actual = doc.getElementById(svgId = "only"))
            assertFailsWith<IllegalArgumentException> { doc.get(svgId = "only", attr = Attributes.data(name = "k")) }
            assertFailsWith<IllegalArgumentException> {
                doc.set(
                    svgId = "only",
                    attr = Attributes.data(name = "k"),
                    value = "v",
                )
            }
        }

    @Test
    fun `a reference to a tspan draws and reports the same as one to a missing id`() =
        runTest {
            for (reference in REFERENCES) {
                val toTspan = projected(body = """<text><tspan id="s">a</tspan></text>$reference""")
                val toNothing = projected(body = """<text><tspan>a</tspan></text>$reference""")

                assertEquals(expected = toNothing, actual = toTspan, message = reference)
            }
        }
}

private const val RECT = """<rect id="s" width="1" height="1"/>"""

private val REFERENCES: List<String> =
    listOf(
        """<use href="#s"/>""",
        """<text>x<tref href="#s"/></text>""",
        """<text><textPath href="#s">x</textPath></text>""",
        """<rect width="9" height="9" fill="url(#s) red" mask="url(#s)" clip-path="url(#s)"/>""",
    )

/** The content of a `<text>`, and what [writeSvg] makes of it. */
private val WRITTEN: Map<String, String> =
    mapOf(
        """a <tspan data-role="name" id="b" data-n="1">b</tspan> c""" to
            """a <tspan id="b" data-role="name" data-n="1">b</tspan> c""",
        """<tspan id="o">x<tspan id="i" data-i="">y</tspan>z</tspan>""" to
            """<tspan id="o">x<tspan id="i" data-i="">y</tspan>z</tspan>""",
        """<tspan id="r">a<tref href="#m"/>b</tspan>""" to """<tspan id="r">a<tref xlink:href="#m"/>b</tspan>""",
        """<tspan id="p" data-k="&lt;&quot;" x="1 2" dy="3" rotate="10" fill="red">ab</tspan>""" to
            """<tspan id="p" x="1 2" dy="3" rotate="10" fill="#ff0000" data-k="&lt;&quot;">ab</tspan>""",
        """<a id="l" data-l="1" href="#x"><tspan id="s">a</tspan></a>""" to
            """<a id="l" xlink:href="#x" data-l="1"><tspan id="s">a</tspan></a>""",
        """<textPath href="#p"><tspan id="s">a</tspan></textPath>""" to
            """<textPath xlink:href="#p"><tspan id="s">a</tspan></textPath>""",
        """a <tspan id="blank"> </tspan> b""" to """a <tspan id="blank"/>b""",
        """<tspan id="empty" data-k="v"/>""" to """<tspan id="empty" data-k="v"/>""",
        """<tspan id="end">a </tspan>""" to """<tspan id="end">a</tspan>""",
        """a <tspan id="hidden" display="none"> x </tspan> b""" to """a <tspan id="hidden" display="none">x </tspan>b""",
        """<tspan id="twice">a</tspan><tspan id="twice">b</tspan>""" to
            """<tspan id="twice">a</tspan><tspan id="twice">b</tspan>""",
    )

private fun document(body: String): String =
    """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink">$body</svg>"""

/** The drawing of [body] and the messages of its projection. */
private suspend fun projected(body: String): List<String> {
    val doc = VektorParser.parse(xml = document(body = body)).doc
    val messages = mutableListOf(doc.drawing())
    ProjectAssembly.pipeline().renderTree(document = doc) { messages += it.message }
    return messages
}
