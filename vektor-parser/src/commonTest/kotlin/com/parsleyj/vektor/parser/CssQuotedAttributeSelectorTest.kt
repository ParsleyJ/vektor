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
                    """<svg><style>rect[data-kind="photo"]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/>""" +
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
                    """<svg><style>rect[data-kind='photo']{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/>""" +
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
                    """<svg><style>rect[data-kind=photo]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
        }

    @Test
    fun `a quoted value does not match an attribute that keeps the quotes`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>rect[data-kind="photo"]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/>""" +
                        """<rect id="q" width="1" height="1" data-kind="&quot;photo&quot;"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
            assertNotEquals(fillOf(result.doc, "p"), fillOf(result.doc, "q"))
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
