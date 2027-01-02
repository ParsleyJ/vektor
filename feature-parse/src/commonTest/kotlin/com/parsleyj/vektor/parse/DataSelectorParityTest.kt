package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.parse.VektorParser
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
                    xml = """<svg><style>[data-kind]{fill:red}</style><rect id="r" width="1" height="1" data-kind="x"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "r"))
        }

    @Test
    fun `a data attribute selector with a value matches only the equal value`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>[data-kind=image]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/>""" +
                            """<rect id="o" width="1" height="1" data-kind="other"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(expected = RED, actual = solidFillOf(doc = result.doc, id = "p"))
            assertNotEquals(illegal = fillOf(doc = result.doc, id = "p"), actual = fillOf(doc = result.doc, id = "o"))
        }

    @Test
    fun `the matched node carries the value the selector matched`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>[data-kind=image]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            assertEquals(
                expected = "image",
                actual = assertNotNull(actual = result.doc.getElementById(svgId = "p")).data["kind"],
            )
        }

    @Test
    fun `a post parse data edit leaves the resolved style unchanged`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>[data-kind=image]{fill:red}</style>""" +
                            """<rect id="p" width="1" height="1" data-kind="image"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val edited = result.doc.set(svgId = "p", attr = Attributes.data(name = "kind"), value = "other")
            assertEquals(
                expected = "other",
                actual = assertNotNull(actual = edited.getElementById(svgId = "p")).data["kind"],
                message = "edit must reach the node",
            )
            assertEquals(
                expected = RED,
                actual = solidFillOf(doc = edited, id = "p"),
                message = "resolved fill must stay the parse-time cascade result",
            )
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
