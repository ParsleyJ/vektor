package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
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
        val result = parseSvgDisplay(raw = "none")
        assertEquals(
            expected = Display.None,
            actual = result,
            message = "\"none\" must coerce to Display.None; got $result",
        )
    }

    @Test
    fun `display inline coerces to Display Inline`() {
        val result = parseSvgDisplay(raw = "inline")
        assertEquals(
            expected = Display.Inline,
            actual = result,
            message = "\"inline\" must coerce to Display.Inline; got $result",
        )
    }

    @Test
    fun `display block coerces to Display Inline as rendered`() {
        // SVG treats any non-none box-generation keyword as "rendered"; block maps to Inline.
        val result = parseSvgDisplay(raw = "block")
        assertEquals(
            expected = Display.Inline,
            actual = result,
            message = "\"block\" must coerce to Display.Inline (rendered); got $result",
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
                    xml = """<svg><rect width="10" height="10" display="none" style="display: inline"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = Display.Inline,
                actual = style.display,
                message =
                    "style=\"display: inline\" must win over display=\"none\" presentation attribute; " +
                        "got ${style.display}",
            )
        }
}
