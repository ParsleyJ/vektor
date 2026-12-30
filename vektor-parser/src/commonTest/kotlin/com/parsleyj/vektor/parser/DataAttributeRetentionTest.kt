package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.set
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
            val result = VektorParser.parse("""<svg><rect id="r" width="1" height="1" data-panel="2"/></svg>""")
            assertEquals(mapOf("panel" to "2"), dataById(result.doc, "r"))
        }

    @Test
    fun `the prefix is stripped and the case of the key is preserved`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect id="r" width="1" height="1" data-slotHint="hero"/></svg>""")
            assertEquals(mapOf("slotHint" to "hero"), dataById(result.doc, "r"))
        }

    @Test
    fun `data is retained on the root svg and on g a use image text gradient symbol and defs`() =
        runTest {
            val result =
                VektorParser.parse(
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
            assertEquals(mapOf("root" to "R"), result.doc.root.data)
            assertEquals(mapOf("defs" to "D"), dataById(result.doc, "d"))
            assertEquals(mapOf("lg" to "LG"), dataById(result.doc, "lg"))
            assertEquals(mapOf("sym" to "SYM"), dataById(result.doc, "sym"))
            assertEquals(mapOf("g" to "G"), dataById(result.doc, "g"))
            assertEquals(mapOf("a" to "A"), dataById(result.doc, "a"))
            assertEquals(mapOf("use" to "USE"), dataById(result.doc, "u"))
            assertEquals(mapOf("image" to "IMG"), dataById(result.doc, "im"))
            assertEquals(mapOf("text" to "TEXT"), dataById(result.doc, "t"))
        }

    @Test
    fun `non data attributes are not in the data map`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg xmlns:foo="urn:example">""" +
                        """<rect id="r" width="1" height="1" fill="red" foo:data-x="1" data-="bad" data-ok="1"/>""" +
                        """</svg>""",
                )
            assertEquals(mapOf("ok" to "1"), dataById(result.doc, "r"))
        }

    @Test
    fun `values are kept raw with spaces and empty strings`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect id="r" width="1" height="1" data-a=" a b " data-e=""/></svg>""")
            assertEquals(mapOf("a" to " a b ", "e" to ""), dataById(result.doc, "r"))
        }

    @Test
    fun `data survives a CSS rule that restyles the same node`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>[data-kind=image]{fill:red}</style>""" +
                        """<rect id="r" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(mapOf("kind" to "image"), dataById(result.doc, "r"))
        }

    @Test
    fun `data survives under CssPolicy None`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><rect id="r" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.None,
                )
            assertEquals(mapOf("kind" to "image"), dataById(result.doc, "r"))
        }

    @Test
    fun `data survives on a switch branch that conditional processing keeps`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><switch>""" +
                        """<rect id="a" width="1" height="1" data-n="1" systemLanguage="zz"/>""" +
                        """<rect id="b" width="1" height="1" data-n="2"/>""" +
                        """</switch></svg>""",
                )
            assertEquals(mapOf("n" to "2"), dataById(result.doc, "b"))
        }

    @Test
    fun `data keeps document order after parse and after a set and a remove`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><rect id="r" width="1" height="1" data-z="1" data-a="2" data-m="3" data-b="4"/></svg>""")
            assertEquals(listOf("z", "a", "m", "b"), dataById(result.doc, "r").keys.toList())
            val edited =
                result.doc
                    .set("r", Attributes.data("a"), null)
                    .set("r", Attributes.data("q"), "5")
                    .set("r", Attributes.data("z"), "9")
            assertEquals(listOf("z", "m", "b", "q"), dataById(edited, "r").keys.toList())
        }

    @Test
    fun `a data attribute inside a pattern tile does not fail the parse`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><pattern id="p" width="2" height="2">""" +
                        """<rect width="1" height="1" data-pr="1"/></pattern></svg>""",
                )
            assertNotNull(result.doc.getElementById("p"))
        }

    @Test
    fun `a node without data-attributes shares the empty map`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect id="r" width="1" height="1"/></svg>""")
            val node = assertNotNull(result.doc.getElementById("r"))
            assertSame(persistentMapOf<String, String>(), node.data)
        }
}

/** The data map of the element with SVG id [id], which the test document must contain. */
private fun dataById(
    doc: SvgDocument,
    id: String,
): Map<String, String> = assertNotNull(doc.getElementById(id)).data
