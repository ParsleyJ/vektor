package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDisplay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for `display` attribute coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgDisplay] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class DisplayParserTest {
    // =========================================================================
    // parseSvgDisplay — pure coercion unit tests
    // =========================================================================

    @Test
    fun `display none attribute coerces to Display None`() {
        val result = parseSvgDisplay("none")
        assertEquals(Display.None, result, "\"none\" must coerce to Display.None; got $result")
    }

    @Test
    fun `display inline coerces to Display Inline`() {
        val result = parseSvgDisplay("inline")
        assertEquals(Display.Inline, result, "\"inline\" must coerce to Display.Inline; got $result")
    }

    @Test
    fun `display block coerces to Display Inline as rendered`() {
        // SVG treats any non-none box-generation keyword as "rendered"; block maps to Inline.
        val result = parseSvgDisplay("block")
        assertEquals(
            Display.Inline,
            result,
            "\"block\" must coerce to Display.Inline (rendered); got $result",
        )
    }

    // =========================================================================
    // End-to-end: style="" overrides presentation attribute
    // =========================================================================

    @Test
    fun `display in a style attribute overrides the presentation attribute`() =
        runTest {
            // presentation attribute: display="none" (would coerce to None)
            // style="" declaration: display: inline (wins, per CSS cascade)
            val result =
                VektorParser.parse(
                    """<svg><rect width="10" height="10" display="none" style="display: inline"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                Display.Inline,
                style.display,
                "style=\"display: inline\" must win over display=\"none\" presentation attribute; " +
                    "got ${style.display}",
            )
        }
}
