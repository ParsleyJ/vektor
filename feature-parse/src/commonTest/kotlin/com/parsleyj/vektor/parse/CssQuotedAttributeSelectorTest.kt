package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * Attribute-selector values may be written bare, in double quotes or in single
 * quotes; the quotes are syntax and must never reach the value compared against
 * the element's attributes.
 */
class CssQuotedAttributeSelectorTest {
    @Test
    fun `a double quoted attribute selector value matches the element`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>rect[data-kind="image"]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                            """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "p"))
            assertNotEquals(illegal = fillOf(doc = result.doc, id = "p"), actual = fillOf(doc = result.doc, id = "o"))
        }

    @Test
    fun `a single quoted attribute selector value matches the element`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>rect[data-kind='image']{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                            """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "p"))
            assertNotEquals(illegal = fillOf(doc = result.doc, id = "p"), actual = fillOf(doc = result.doc, id = "o"))
        }

    @Test
    fun `an unquoted attribute selector value still matches the element`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>rect[data-kind=image]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "p"))
        }

    @Test
    fun `a quoted value does not match an attribute that keeps the quotes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>rect[data-kind="image"]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                            """<rect id="q" width="1" height="1" data-kind="&quot;image&quot;"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "p"))
            assertNotEquals(illegal = fillOf(doc = result.doc, id = "p"), actual = fillOf(doc = result.doc, id = "q"))
        }

    @Test
    fun `escaped quotes do not end selector strings or split the selector list`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """<svg><style>rect[data-x="a\"b],c"],rect[data-x='d\'e],f'],#other{fill:red}</style>""" +
                                """<rect id="double" data-x='a"b],c'/><rect id="single" data-x="d'e],f"/>""" +
                                """<rect id="other"/><rect id="miss" data-x='a"b]'/></svg>""",
                    ).doc
            for (id in listOf("double", "single", "other")) {
                assertEquals(expected = RED, actual = solidFillOf(doc = doc, id = id))
            }
            assertNotEquals(illegal = fillOf(doc = doc, id = "other"), actual = fillOf(doc = doc, id = "miss"))
        }

    @Test
    fun `quoted escapes decode hex plain characters and escaped line breaks`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """
                            <svg><style>
                            rect[data-x="a\22 b\]\
                            ,\1F600\0\D800\110000"]{fill:red}
                            </style>
                            <rect id="p" data-x='a"b],😀���'/>
                            </svg>
                            """.trimIndent(),
                    ).doc
            assertEquals(expected = RED, actual = solidFillOf(doc = doc, id = "p"))
        }

    @Test
    fun `unquoted identifiers decode escaped brackets and hex with one trailing space`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """<svg><style>rect[data-x=\61 b\]]{fill:red}</style>""" +
                                """<rect id="p" data-x="ab]"/><rect id="miss" data-x="a b]"/></svg>""",
                    ).doc
            assertEquals(expected = RED, actual = solidFillOf(doc = doc, id = "p"))
            assertNotEquals(illegal = fillOf(doc = doc, id = "p"), actual = fillOf(doc = doc, id = "miss"))
        }

    @Test
    fun `id and class escapes stay in the selector name`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """<svg><style>#a\:b,.a\+b,.a\2e b,#a\,c,#space\ ,#\31  rect{fill:red}</style>""" +
                                """<rect id="a:b"/><rect id="plus" class="a+b"/><rect id="dot" class="a.b"/>""" +
                                """<rect id="a,c"/><rect id="space "/><g id="1"><rect id="descendant"/></g>""" +
                                """<rect id="miss" class="ab"/></svg>""",
                    ).doc
            val ids = listOf("a:b", "plus", "dot", "a,c", "space ", "descendant")
            assertEquals(
                expected =
                    ids.associateWith {
                        Paint.Solid(color = RED)
                    },
                actual = ids.associateWith { fillOf(doc = doc, id = it) },
            )
            assertNotEquals(illegal = fillOf(doc = doc, id = "a:b"), actual = fillOf(doc = doc, id = "miss"))
        }
}

private val RED: Color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)

/** The fill paint resolved on the element with SVG id [id] in [doc], or `null` when it has none. */
private fun fillOf(
    doc: SvgDocument,
    id: String,
): Paint? = doc.get(svgId = id, attr = Attributes.Style).fill

/** The solid fill colour resolved on the element with SVG id [id] in [doc]. */
private fun solidFillOf(
    doc: SvgDocument,
    id: String,
): Color {
    val fill = assertNotNull(actual = fillOf(doc = doc, id = id))
    return assertIs<Paint.Solid>(value = fill).color
}
