package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTextDecoration
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `text-decoration` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgTextDecoration] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class TextDecorationParseTest {
    // =========================================================================
    // parseSvgTextDecoration — pure coercion unit tests
    // =========================================================================

    @Test
    fun `underline coerces to underline only`() {
        val result = parseSvgTextDecoration(raw = "underline")
        assertEquals(
            expected = TextDecoration(underline = true, overline = false, lineThrough = false),
            actual = result,
            message = "\"underline\" must coerce to underline=true, rest false; got $result",
        )
    }

    @Test
    fun `overline coerces to overline only`() {
        val result = parseSvgTextDecoration(raw = "overline")
        assertEquals(
            expected = TextDecoration(underline = false, overline = true, lineThrough = false),
            actual = result,
            message = "\"overline\" must coerce to overline=true, rest false; got $result",
        )
    }

    @Test
    fun `line-through coerces to lineThrough only`() {
        val result = parseSvgTextDecoration(raw = "line-through")
        assertEquals(
            expected = TextDecoration(underline = false, overline = false, lineThrough = true),
            actual = result,
            message = "\"line-through\" must coerce to lineThrough=true, rest false; got $result",
        )
    }

    @Test
    fun `underline overline line-through coerces to all three true`() {
        val result = parseSvgTextDecoration(raw = "underline overline line-through")
        assertEquals(
            expected = TextDecoration(underline = true, overline = true, lineThrough = true),
            actual = result,
            message = "all three space-separated tokens must set all three fields; got $result",
        )
    }

    @Test
    fun `none coerces to NONE sentinel`() {
        val result = parseSvgTextDecoration(raw = "none")
        assertEquals(
            expected = TextDecoration.NONE,
            actual = result,
            message = "\"none\" must coerce to TextDecoration.NONE; got $result",
        )
    }

    @Test
    fun `comma-separated tokens yield NONE because comma is not a valid separator`() {
        // SVG text-decoration allows only space-separated tokens; a comma-
        // delimited string must fail to match any keyword and produce NONE.
        val result = parseSvgTextDecoration(raw = "underline,overline,line-through")
        assertEquals(
            expected = TextDecoration.NONE,
            actual = result,
            message = "comma-separated tokens must not parse; expected NONE but got $result",
        )
    }

    @Test
    fun `concatenated tokens without spaces yield NONE`() {
        // Must split-then-match exact tokens, not substring-contains.
        val result = parseSvgTextDecoration(raw = "underlineoverlineline-through")
        assertEquals(
            expected = TextDecoration.NONE,
            actual = result,
            message = "concatenated tokens without spaces must not match; expected NONE but got $result",
        )
    }

    /** @covers SVG11.10.12.01 */
    @Test
    fun `blink alone yields NONE because blink is parse-and-ignore`() {
        val result = parseSvgTextDecoration(raw = "blink")
        assertEquals(
            expected = TextDecoration.NONE,
            actual = result,
            message = "\"blink\" is a known-but-ignored token; expected NONE but got $result",
        )
    }

    @Test
    fun `underline blink yields underline only because blink is ignored`() {
        val result = parseSvgTextDecoration(raw = "underline blink")
        assertEquals(
            expected = TextDecoration(underline = true, overline = false, lineThrough = false),
            actual = result,
            message = "\"underline blink\" — blink ignored, underline kept; got $result",
        )
    }

    @Test
    fun `Underline with capital U coerces to underline — case insensitive`() {
        val result = parseSvgTextDecoration(raw = "Underline")
        assertEquals(
            expected = TextDecoration(underline = true, overline = false, lineThrough = false),
            actual = result,
            message = "keyword matching must be case-insensitive; \"Underline\" must parse as underline; got $result",
        )
    }

    @Test
    fun `empty string coerces to null`() {
        // Matches the convention of other coercers: blank input → null (unset).
        val result = parseSvgTextDecoration(raw = "")
        assertNull(actual = result, message = "empty string must coerce to null (unset); got $result")
    }

    @Test
    fun `whitespace-only string coerces to null`() {
        val result = parseSvgTextDecoration(raw = "   ")
        assertNull(actual = result, message = "whitespace-only string must coerce to null (unset); got $result")
    }

    @Test
    fun `unknown keyword coerces to null`() {
        // An entirely unrecognised keyword (not in the accepted set, not blink)
        // must return null so the caller warns and leaves the attribute unset.
        val result = parseSvgTextDecoration(raw = "bogus-decoration")
        assertNull(actual = result, message = "an unknown keyword must coerce to null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `text-decoration presentation attribute on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" text-decoration="underline">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = TextDecoration(underline = true, overline = false, lineThrough = false),
                actual = style.textDecoration,
                message =
                    "presentation attribute text-decoration=\"underline\" must parse to underline=true; " +
                        "got ${style.textDecoration}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute wins over presentation attribute
    // =========================================================================

    @Test
    fun `text-decoration in style attribute overrides the presentation attribute`() =
        runTest {
            // presentation attribute: text-decoration="overline"
            // style="" declaration: text-decoration: underline (wins, per CSS cascade)
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" text-decoration="overline" style="text-decoration: underline">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = TextDecoration(underline = true, overline = false, lineThrough = false),
                actual = style.textDecoration,
                message =
                    "style=\"text-decoration: underline\" must win over text-decoration=\"overline\" " +
                        "presentation attribute; got ${style.textDecoration}",
            )
        }
}
