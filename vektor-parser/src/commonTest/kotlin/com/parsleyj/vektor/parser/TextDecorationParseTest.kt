package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgTextDecoration
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `text-decoration` coercion (TXT-1).
 *
 * Covers:
 * - Pure coercion via [parseSvgTextDecoration] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #188 GREEN implements the real [parseSvgTextDecoration].
 */
class TextDecorationParseTest {
    // =========================================================================
    // parseSvgTextDecoration — pure coercion unit tests
    // =========================================================================

    @Test
    fun `underline coerces to underline only`() {
        val result = parseSvgTextDecoration("underline")
        assertEquals(
            TextDecoration(underline = true, overline = false, lineThrough = false),
            result,
            "\"underline\" must coerce to underline=true, rest false; got $result",
        )
    }

    @Test
    fun `overline coerces to overline only`() {
        val result = parseSvgTextDecoration("overline")
        assertEquals(
            TextDecoration(underline = false, overline = true, lineThrough = false),
            result,
            "\"overline\" must coerce to overline=true, rest false; got $result",
        )
    }

    @Test
    fun `line-through coerces to lineThrough only`() {
        val result = parseSvgTextDecoration("line-through")
        assertEquals(
            TextDecoration(underline = false, overline = false, lineThrough = true),
            result,
            "\"line-through\" must coerce to lineThrough=true, rest false; got $result",
        )
    }

    @Test
    fun `underline overline line-through coerces to all three true`() {
        val result = parseSvgTextDecoration("underline overline line-through")
        assertEquals(
            TextDecoration(underline = true, overline = true, lineThrough = true),
            result,
            "all three space-separated tokens must set all three fields; got $result",
        )
    }

    @Test
    fun `none coerces to NONE sentinel`() {
        val result = parseSvgTextDecoration("none")
        assertEquals(
            TextDecoration.NONE,
            result,
            "\"none\" must coerce to TextDecoration.NONE; got $result",
        )
    }

    @Test
    fun `comma-separated tokens yield NONE because comma is not a valid separator`() {
        // SVG text-decoration allows only space-separated tokens; a comma-
        // delimited string must fail to match any keyword and produce NONE.
        val result = parseSvgTextDecoration("underline,overline,line-through")
        assertEquals(
            TextDecoration.NONE,
            result,
            "comma-separated tokens must not parse; expected NONE but got $result",
        )
    }

    @Test
    fun `concatenated tokens without spaces yield NONE`() {
        // Must split-then-match exact tokens, not substring-contains.
        val result = parseSvgTextDecoration("underlineoverlineline-through")
        assertEquals(
            TextDecoration.NONE,
            result,
            "concatenated tokens without spaces must not match; expected NONE but got $result",
        )
    }

    /** @covers SVG11.10.12.01 */
    @Test
    fun `blink alone yields NONE because blink is parse-and-ignore`() {
        val result = parseSvgTextDecoration("blink")
        assertEquals(
            TextDecoration.NONE,
            result,
            "\"blink\" is a known-but-ignored token; expected NONE but got $result",
        )
    }

    @Test
    fun `underline blink yields underline only because blink is ignored`() {
        val result = parseSvgTextDecoration("underline blink")
        assertEquals(
            TextDecoration(underline = true, overline = false, lineThrough = false),
            result,
            "\"underline blink\" — blink ignored, underline kept; got $result",
        )
    }

    @Test
    fun `Underline with capital U coerces to underline — case insensitive`() {
        val result = parseSvgTextDecoration("Underline")
        assertEquals(
            TextDecoration(underline = true, overline = false, lineThrough = false),
            result,
            "keyword matching must be case-insensitive; \"Underline\" must parse as underline; got $result",
        )
    }

    @Test
    fun `empty string coerces to null`() {
        // Matches the convention of other coercers: blank input → null (unset).
        val result = parseSvgTextDecoration("")
        assertNull(result, "empty string must coerce to null (unset); got $result")
    }

    @Test
    fun `whitespace-only string coerces to null`() {
        val result = parseSvgTextDecoration("   ")
        assertNull(result, "whitespace-only string must coerce to null (unset); got $result")
    }

    @Test
    fun `unknown keyword coerces to null`() {
        // An entirely unrecognised keyword (not in the accepted set, not blink)
        // must return null so the caller warns and leaves the attribute unset.
        val result = parseSvgTextDecoration("bogus-decoration")
        assertNull(result, "an unknown keyword must coerce to null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `text-decoration presentation attribute on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" text-decoration="underline">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                TextDecoration(underline = true, overline = false, lineThrough = false),
                style.textDecoration,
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
                parse(
                    """<svg><text x="0" y="0" text-decoration="overline" style="text-decoration: underline">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                TextDecoration(underline = true, overline = false, lineThrough = false),
                style.textDecoration,
                "style=\"text-decoration: underline\" must win over text-decoration=\"overline\" " +
                    "presentation attribute; got ${style.textDecoration}",
            )
        }
}
