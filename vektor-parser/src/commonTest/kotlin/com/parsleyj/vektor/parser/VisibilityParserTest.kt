package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgVisibility
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `visibility` attribute coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgVisibility] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class VisibilityParserTest {
    // =========================================================================
    // parseSvgVisibility — pure coercion unit tests
    // =========================================================================

    @Test
    fun `visibility hidden coerces to Hidden`() {
        val result = parseSvgVisibility("hidden")
        assertEquals(Visibility.Hidden, result, "\"hidden\" must coerce to Visibility.Hidden; got $result")
    }

    @Test
    fun `visibility visible coerces to Visible`() {
        val result = parseSvgVisibility("visible")
        assertEquals(Visibility.Visible, result, "\"visible\" must coerce to Visibility.Visible; got $result")
    }

    @Test
    fun `visibility collapse coerces to Hidden`() {
        // SVG spec: `collapse` behaves identically to `hidden` for non-row/column elements.
        val result = parseSvgVisibility("collapse")
        assertEquals(Visibility.Hidden, result, "\"collapse\" must coerce to Visibility.Hidden; got $result")
    }

    @Test
    fun `unknown visibility keyword coerces to null`() {
        val result = parseSvgVisibility("bogus")
        assertNull(result, "an unknown visibility keyword must coerce to null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: style="" overrides presentation attribute
    // =========================================================================

    @Test
    fun `visibility in a style attribute overrides the presentation attribute`() =
        runTest {
            // presentation attribute: visibility="visible" (would coerce to Visible)
            // style="" declaration: visibility:hidden (wins, per CSS cascade)
            val result =
                VektorParser.parse(
                    """<svg><rect width="10" height="10" visibility="visible" style="visibility:hidden"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                Visibility.Hidden,
                style.visibility,
                "style=\"visibility:hidden\" must win over visibility=\"visible\" presentation attribute; " +
                    "got ${style.visibility}",
            )
        }
}
