package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDirection
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `direction` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgDirection] (unit level).
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class DirectionParseTest {
    // =========================================================================
    // parseSvgDirection — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `ltr maps to LTR`() {
        val result = parseSvgDirection(raw = "ltr")
        assertEquals(
            expected = Direction.LTR,
            actual = result,
            message = "\"ltr\" must coerce to Direction.LTR; got $result",
        )
    }

    @Test
    fun `rtl maps to RTL`() {
        val result = parseSvgDirection(raw = "rtl")
        assertEquals(
            expected = Direction.RTL,
            actual = result,
            message = "\"rtl\" must coerce to Direction.RTL; got $result",
        )
    }

    @Test
    fun `RTL uppercase is case insensitive`() {
        val result = parseSvgDirection(raw = "RTL")
        assertEquals(
            expected = Direction.RTL,
            actual = result,
            message = "\"RTL\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // parseSvgDirection — reject / unset cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgDirection(raw = "")
        assertNull(
            actual = result,
            message = "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgDirection(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" must return null (handled by cascade plumbing); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgDirection(raw = "diagonal")
        assertNull(
            actual = result,
            message = "\"diagonal\" is not a valid direction keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `direction presentation attribute rtl on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" direction="rtl">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = Direction.RTL,
                actual = style.direction,
                message =
                    "presentation attribute direction=\"rtl\" must parse to Direction.RTL; " +
                        "got ${style.direction}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `direction in style attribute rtl on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="direction:rtl">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = Direction.RTL,
                actual = style.direction,
                message =
                    "style=\"direction:rtl\" must parse to Direction.RTL; " +
                        "got ${style.direction}",
            )
        }
}
