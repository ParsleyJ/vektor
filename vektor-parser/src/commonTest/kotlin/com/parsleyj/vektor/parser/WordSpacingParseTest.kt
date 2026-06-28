package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgWordSpacing
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `word-spacing` coercion (TXT-5).
 *
 * Covers:
 * - Pure coercion via [parseSvgWordSpacing] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #192 GREEN implements the real [parseSvgWordSpacing].
 * The stub always returns `null`, so every test that asserts a non-null
 * value will fail for the right reason ("received null instead of expected
 * value"). The two end-to-end tests will fail because the parsed
 * `SvgText.style.wordSpacing` stays `null` instead of `10f`.
 */
class WordSpacingParseTest {
    // =========================================================================
    // parseSvgWordSpacing — pure coercion unit tests
    // =========================================================================

    @Test
    fun `normal maps to zero`() {
        val result = parseSvgWordSpacing("normal")
        assertEquals(
            0f,
            result,
            "\"normal\" must coerce to 0f (the SVG initial/normal value); got $result",
        )
    }

    @Test
    fun `bare zero maps to zero`() {
        val result = parseSvgWordSpacing("0")
        assertEquals(
            0f,
            result,
            "\"0\" (unitless) must coerce to 0f; got $result",
        )
    }

    @Test
    fun `positive unitless integer maps to itself in user units`() {
        val result = parseSvgWordSpacing("10")
        assertEquals(
            10f,
            result,
            "\"10\" (unitless) must coerce to 10f user units; got $result",
        )
    }

    @Test
    fun `negative unitless integer is valid`() {
        // word-spacing allows negative values per the SVG spec.
        val result = parseSvgWordSpacing("-5")
        assertEquals(
            -5f,
            result,
            "\"-5\" (negative unitless) must coerce to -5f; got $result",
        )
    }

    @Test
    fun `two mm resolves to about 7 point 56 user units`() {
        // 2 mm at CSS 96 dpi = 2 * 96 / 25.4 ≈ 7.5591 user units.
        // The tolerance covers float arithmetic across platforms.
        val result = parseSvgWordSpacing("2mm")
        val expected = 2f * 96f / 25.4f // ≈ 7.5591
        assertEquals(
            expected,
            result ?: Float.NaN,
            absoluteTolerance = 0.01f,
            message = "\"2mm\" must resolve to ≈${expected}f user units (2*96/25.4); got $result",
        )
    }

    @Test
    fun `percent resolves against the 16 unit font size base`() {
        // v1 best-effort: % resolves against viewportRefLength = 16 (the parser's
        // fixed fallback, same as parseSvgLetterSpacing). So "5%" → 5/100 * 16 = 0.8f.
        val result = parseSvgWordSpacing("5%")
        assertEquals(
            0.8f,
            result ?: Float.NaN,
            absoluteTolerance = 0.01f,
            message = "\"5%\" must resolve to ≈0.8f (5/100 * 16, font-size base); got $result",
        )
    }

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgWordSpacing("abc")
        assertNull(result, "\"abc\" is not a valid length; must return null; got $result")
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgWordSpacing("")
        assertNull(result, "empty string must return null (unset); got $result")
    }

    @Test
    fun `whitespace-only input returns null`() {
        val result = parseSvgWordSpacing("   ")
        assertNull(result, "whitespace-only string must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `word-spacing presentation attribute on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" word-spacing="10">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                10f,
                style.wordSpacing,
                "presentation attribute word-spacing=\"10\" must parse to 10f user units; " +
                    "got ${style.wordSpacing}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute wins over presentation attribute
    // =========================================================================

    @Test
    fun `word-spacing in style attribute sets spacing on the text element`() =
        runTest {
            // style="" declaration: word-spacing: 10 (user units)
            val result =
                parse(
                    """<svg><text x="0" y="0" style="word-spacing:10">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                10f,
                style.wordSpacing,
                "style=\"word-spacing:10\" must parse to 10f user units; " +
                    "got ${style.wordSpacing}",
            )
        }
}
