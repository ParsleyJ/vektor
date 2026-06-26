package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgDirection
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `direction` coercion (TXT-3 #190).
 *
 * Covers:
 * - Pure coercion via [parseSvgDirection] (unit level).
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * **Why tests fail at scaffold:**
 * [parseSvgDirection] is stubbed to return `null` unconditionally, so every
 * test that asserts a non-null [Direction] value fails with
 * "expected X but got null". The end-to-end tests will also fail because
 * the parsed `SvgText.style.direction` stays `null` instead of the expected
 * [Direction] value.
 */
class DirectionParseTest {
    // =========================================================================
    // parseSvgDirection — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `ltr maps to LTR`() {
        val result = parseSvgDirection("ltr")
        assertEquals(
            Direction.LTR,
            result,
            "\"ltr\" must coerce to Direction.LTR; got $result",
        )
    }

    @Test
    fun `rtl maps to RTL`() {
        val result = parseSvgDirection("rtl")
        assertEquals(
            Direction.RTL,
            result,
            "\"rtl\" must coerce to Direction.RTL; got $result",
        )
    }

    @Test
    fun `RTL uppercase is case insensitive`() {
        val result = parseSvgDirection("RTL")
        assertEquals(
            Direction.RTL,
            result,
            "\"RTL\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // parseSvgDirection — reject / unset cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgDirection("")
        assertNull(
            result,
            "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgDirection("inherit")
        assertNull(
            result,
            "\"inherit\" must return null (handled by cascade plumbing); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgDirection("diagonal")
        assertNull(
            result,
            "\"diagonal\" is not a valid direction keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `direction presentation attribute rtl on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" direction="rtl">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                Direction.RTL,
                style.direction,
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
                parse(
                    """<svg><text x="0" y="0" style="direction:rtl">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                Direction.RTL,
                style.direction,
                "style=\"direction:rtl\" must parse to Direction.RTL; " +
                    "got ${style.direction}",
            )
        }
}
