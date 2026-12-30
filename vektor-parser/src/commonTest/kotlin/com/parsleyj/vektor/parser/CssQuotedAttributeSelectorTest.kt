package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.get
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
                    """<svg><style>rect[data-kind="image"]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                        """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
            assertNotEquals(fillOf(result.doc, "p"), fillOf(result.doc, "o"))
        }

    @Test
    fun `a single quoted attribute selector value matches the element`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>rect[data-kind='image']{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                        """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
            assertNotEquals(fillOf(result.doc, "p"), fillOf(result.doc, "o"))
        }

    @Test
    fun `an unquoted attribute selector value still matches the element`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>rect[data-kind=image]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
        }

    @Test
    fun `a quoted value does not match an attribute that keeps the quotes`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>rect[data-kind="image"]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                        """<rect id="q" width="1" height="1" data-kind="&quot;image&quot;"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
            assertNotEquals(fillOf(result.doc, "p"), fillOf(result.doc, "q"))
        }

    @Test
    fun `escaped quotes do not end selector strings or split the selector list`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><style>rect[data-x="a\"b],c"],rect[data-x='d\'e],f'],#other{fill:red}</style>""" +
                            """<rect id="double" data-x='a"b],c'/><rect id="single" data-x="d'e],f"/>""" +
                            """<rect id="other"/><rect id="miss" data-x='a"b]'/></svg>""",
                    ).doc
            for (id in listOf("double", "single", "other")) {
                assertEquals(RED, solidFillOf(doc, id))
            }
            assertNotEquals(fillOf(doc, "other"), fillOf(doc, "miss"))
        }

    @Test
    fun `quoted escapes decode hex plain characters and escaped line breaks`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """
                        <svg><style>
                        rect[data-x="a\22 b\]\
                        ,\1F600\0\D800\110000"]{fill:red}
                        </style>
                        <rect id="p" data-x='a"b],😀���'/>
                        </svg>
                        """.trimIndent(),
                    ).doc
            assertEquals(RED, solidFillOf(doc, "p"))
        }

    @Test
    fun `unquoted identifiers decode escaped brackets and hex with one trailing space`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><style>rect[data-x=\61 b\]]{fill:red}</style>""" +
                            """<rect id="p" data-x="ab]"/><rect id="miss" data-x="a b]"/></svg>""",
                    ).doc
            assertEquals(RED, solidFillOf(doc, "p"))
            assertNotEquals(fillOf(doc, "p"), fillOf(doc, "miss"))
        }

    @Test
    fun `id and class escapes stay in the selector name`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><style>#a\:b,.a\+b,.a\2e b,#a\,c,#space\ ,#\31  rect{fill:red}</style>""" +
                            """<rect id="a:b"/><rect id="plus" class="a+b"/><rect id="dot" class="a.b"/>""" +
                            """<rect id="a,c"/><rect id="space "/><g id="1"><rect id="descendant"/></g>""" +
                            """<rect id="miss" class="ab"/></svg>""",
                    ).doc
            val ids = listOf("a:b", "plus", "dot", "a,c", "space ", "descendant")
            assertEquals(ids.associateWith { Paint.Solid(RED) }, ids.associateWith { fillOf(doc, it) })
            assertNotEquals(fillOf(doc, "a:b"), fillOf(doc, "miss"))
        }
}

private val RED: Color = Color.Resolved(1f, 0f, 0f, 1f)

/** The fill paint resolved on the element with SVG id [id] in [doc], or `null` when it has none. */
private fun fillOf(
    doc: SvgDocument,
    id: String,
): Paint? = doc.get(id, Attributes.Style).fill

/** The solid fill colour resolved on the element with SVG id [id] in [doc]. */
private fun solidFillOf(
    doc: SvgDocument,
    id: String,
): Color {
    val fill = assertNotNull(fillOf(doc, id))
    return assertIs<Paint.Solid>(fill).color
}
