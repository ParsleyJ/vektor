package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * ADR-0025 §1: `data-*` attributes survive parse into [SvgNode.data], keyed
 * without the prefix and with raw values, on every element kind.
 */
class DataAttributeRetentionTest {
    @Test
    fun `data-panel on a rect becomes the panel entry of its data map`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1" data-panel="2"/></svg>""")
            assertEquals(expected = mapOf(pair = "panel" to "2"), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `the prefix is stripped and the case of the key is preserved`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect id="r" width="1" height="1" data-slotHint="hero"/></svg>""",
                )
            assertEquals(expected = mapOf(pair = "slotHint" to "hero"), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `data is retained on the root svg and on g a use image text gradient symbol and defs`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg xmlns:xlink="http://www.w3.org/1999/xlink" id="root" data-root="R">""" +
                            """<defs id="d" data-defs="D">""" +
                            """<linearGradient id="lg" data-lg="LG"><stop offset="0"/></linearGradient>""" +
                            """<symbol id="sym" data-sym="SYM"><rect width="1" height="1"/></symbol>""" +
                            """</defs>""" +
                            """<g id="g" data-g="G"><rect width="1" height="1"/></g>""" +
                            """<a id="a" href="#x" data-a="A"><rect width="1" height="1"/></a>""" +
                            """<use id="u" xlink:href="#g" data-use="USE"/>""" +
                            """<image id="im" width="1" height="1" href="x.png" data-image="IMG"/>""" +
                            """<text id="t" data-text="TEXT">hi</text>""" +
                            """</svg>""",
                )
            assertEquals(expected = mapOf(pair = "root" to "R"), actual = result.doc.root.data)
            assertEquals(expected = mapOf(pair = "defs" to "D"), actual = dataById(doc = result.doc, id = "d"))
            assertEquals(expected = mapOf(pair = "lg" to "LG"), actual = dataById(doc = result.doc, id = "lg"))
            assertEquals(expected = mapOf(pair = "sym" to "SYM"), actual = dataById(doc = result.doc, id = "sym"))
            assertEquals(expected = mapOf(pair = "g" to "G"), actual = dataById(doc = result.doc, id = "g"))
            assertEquals(expected = mapOf(pair = "a" to "A"), actual = dataById(doc = result.doc, id = "a"))
            assertEquals(expected = mapOf(pair = "use" to "USE"), actual = dataById(doc = result.doc, id = "u"))
            assertEquals(expected = mapOf(pair = "image" to "IMG"), actual = dataById(doc = result.doc, id = "im"))
            assertEquals(expected = mapOf(pair = "text" to "TEXT"), actual = dataById(doc = result.doc, id = "t"))
        }

    @Test
    fun `non data attributes are not in the data map`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg xmlns:foo="urn:example">""" +
                            """<rect id="r" width="1" height="1" fill="red" foo:data-x="1" data-="bad" data-ok="1"/>""" +
                            """</svg>""",
                )
            assertEquals(expected = mapOf(pair = "ok" to "1"), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `values are kept raw with spaces and empty strings`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1" data-a=" a b " data-e=""/></svg>""")
            assertEquals(expected = mapOf("a" to " a b ", "e" to ""), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `data survives a CSS rule that restyles the same node`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>[data-kind=image]{fill:red}</style>""" +
                            """<rect id="r" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = mapOf(pair = "kind" to "image"), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `data survives under CssPolicy None`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect id="r" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.None,
                )
            assertEquals(expected = mapOf(pair = "kind" to "image"), actual = dataById(doc = result.doc, id = "r"))
        }

    @Test
    fun `data survives on a switch branch that conditional processing keeps`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><switch>""" +
                            """<rect id="a" width="1" height="1" data-n="1" systemLanguage="zz"/>""" +
                            """<rect id="b" width="1" height="1" data-n="2"/>""" +
                            """</switch></svg>""",
                )
            assertEquals(expected = mapOf(pair = "n" to "2"), actual = dataById(doc = result.doc, id = "b"))
        }

    @Test
    fun `data keeps document order after parse and after a set and a remove`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect id="r" width="1" height="1" data-z="1" data-a="2" data-m="3" data-b="4"/></svg>""",
                )
            assertEquals(
                expected = listOf("z", "a", "m", "b"),
                actual = dataById(doc = result.doc, id = "r").keys.toList(),
            )
            val edited =
                result.doc
                    .set(svgId = "r", attr = Attributes.data(name = "a"), value = null)
                    .set(svgId = "r", attr = Attributes.data(name = "q"), value = "5")
                    .set(svgId = "r", attr = Attributes.data(name = "z"), value = "9")
            assertEquals(expected = listOf("z", "m", "b", "q"), actual = dataById(doc = edited, id = "r").keys.toList())
        }

    @Test
    fun `a data attribute inside a pattern tile does not fail the parse`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><pattern id="p" width="2" height="2">""" +
                            """<rect width="1" height="1" data-pr="1"/></pattern></svg>""",
                )
            assertNotNull(actual = result.doc.getElementById(svgId = "p"))
        }

    @Test
    fun `a node without data-attributes shares the empty map`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1"/></svg>""")
            val node = assertNotNull(actual = result.doc.getElementById(svgId = "r"))
            assertSame(expected = persistentMapOf<String, String>(), actual = node.data)
        }
}

/** The data map of the element with SVG id [id], which the test document must contain. */
private fun dataById(
    doc: SvgDocument,
    id: String,
): Map<String, String> = assertNotNull(actual = doc.getElementById(svgId = id)).data
