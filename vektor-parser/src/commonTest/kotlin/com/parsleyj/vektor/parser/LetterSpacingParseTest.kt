package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLetterSpacing
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `letter-spacing` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgLetterSpacing] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class LetterSpacingParseTest {
    // =========================================================================
    // parseSvgLetterSpacing — pure coercion unit tests
    // =========================================================================

    @Test
    fun `normal maps to zero`() {
        val result = parseSvgLetterSpacing(raw = "normal")
        assertEquals(
            expected = 0f,
            actual = result,
            message = "\"normal\" must coerce to 0f (the SVG initial/normal value); got $result",
        )
    }

    @Test
    fun `bare zero maps to zero`() {
        val result = parseSvgLetterSpacing(raw = "0")
        assertEquals(
            expected = 0f,
            actual = result,
            message = "\"0\" (unitless) must coerce to 0f; got $result",
        )
    }

    @Test
    fun `positive unitless integer maps to itself in user units`() {
        val result = parseSvgLetterSpacing(raw = "3")
        assertEquals(
            expected = 3f,
            actual = result,
            message = "\"3\" (unitless) must coerce to 3f user units; got $result",
        )
    }

    @Test
    fun `negative unitless integer is valid and maps to its negative user-unit value`() {
        // letter-spacing allows negative values per the SVG spec.
        val result = parseSvgLetterSpacing(raw = "-3")
        assertEquals(
            expected = -3f,
            actual = result,
            message = "\"-3\" (negative unitless) must coerce to -3f; got $result",
        )
    }

    @Test
    fun `one mm resolves to approximately 3 point 78 user units`() {
        // 1 mm at CSS 96 dpi = 96 / 25.4 ≈ 3.7795 user units.
        // The tolerance covers float arithmetic across platforms.
        val result = parseSvgLetterSpacing(raw = "1mm")
        val expected = 96f / 25.4f // ≈ 3.7795
        assertEquals(
            expected = expected,
            actual = result ?: Float.NaN,
            absoluteTolerance = 0.01f,
            message = "\"1mm\" must resolve to ≈${expected}f user units (96/25.4); got $result",
        )
    }

    @Test
    fun `percent resolves against the 16-unit font-size base`() {
        // best-effort: % resolves against viewportRefLength = 16 (the parser's
        // fixed fallback, same as parseSvgFontSize). So "5%" → 5/100 * 16 = 0.8f.
        //
        // Note: the SVG spec says % resolves against font-size (not viewport); a
        // fully correct implementation would need the parent's resolved font size.
        // The parser approximates with 16 because the parser has no layout context.
        val result = parseSvgLetterSpacing(raw = "5%")
        assertEquals(
            expected = 0.8f,
            actual = result ?: Float.NaN,
            absoluteTolerance = 0.01f,
            message = "\"5%\" must resolve to ≈0.8f (5/100 * 16, font-size base); got $result",
        )
    }

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgLetterSpacing(raw = "abc")
        assertNull(actual = result, message = "\"abc\" is not a valid length; must return null; got $result")
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgLetterSpacing(raw = "")
        assertNull(actual = result, message = "empty string must return null (unset); got $result")
    }

    @Test
    fun `whitespace-only input returns null`() {
        val result = parseSvgLetterSpacing(raw = "   ")
        assertNull(actual = result, message = "whitespace-only string must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `letter-spacing presentation attribute on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" letter-spacing="5">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = 5f,
                actual = style.letterSpacing,
                message =
                    "presentation attribute letter-spacing=\"5\" must parse to 5f user units; " +
                        "got ${style.letterSpacing}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute wins over presentation attribute
    // =========================================================================

    @Test
    fun `letter-spacing in style attribute sets spacing on the text element`() =
        runTest {
            // style="" declaration: letter-spacing: 5 (user units)
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="letter-spacing:5">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = 5f,
                actual = style.letterSpacing,
                message =
                    "style=\"letter-spacing:5\" must parse to 5f user units; " +
                        "got ${style.letterSpacing}",
            )
        }
}
