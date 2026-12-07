package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * ADR-0025 §4: CSS `[data-x]` selectors keep matching the raw attribute list,
 * the matched node's `data` agrees with it, and the cascade is baked at parse
 * time, so a later data edit does not restyle.
 */
class DataSelectorParityTest {
    @Test
    fun `a data attribute selector without a value still applies the rule`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>[data-kind]{fill:red}</style><rect id="r" width="1" height="1" data-kind="x"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "r"))
        }

    @Test
    fun `a data attribute selector with a value matches only the equal value`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>[data-kind=photo]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/>""" +
                        """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(RED, solidFillOf(result.doc, "p"))
            assertNotEquals(fillOf(result.doc, "p"), fillOf(result.doc, "o"))
        }

    @Test
    fun `the matched node carries the value the selector matched`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>[data-kind=photo]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals("photo", assertNotNull(result.doc.getElementById("p")).data["kind"])
        }

    @Test
    fun `a post parse data edit leaves the resolved style unchanged`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><style>[data-kind=photo]{fill:red}</style>""" +
                        """<rect id="p" width="1" height="1" data-kind="photo"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val edited = result.doc.set("p", Attributes.data("kind"), "other")
            assertEquals("other", assertNotNull(edited.getElementById("p")).data["kind"], "edit must reach the node")
            assertEquals(RED, solidFillOf(edited, "p"), "resolved fill must stay the parse-time cascade result")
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
