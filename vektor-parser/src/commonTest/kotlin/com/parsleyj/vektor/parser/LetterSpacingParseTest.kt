package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgLetterSpacing
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `letter-spacing` coercion (TXT-2).
 *
 * Covers:
 * - Pure coercion via [parseSvgLetterSpacing] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #189 GREEN implements the real [parseSvgLetterSpacing].
 * The stub always returns `null`, so every test that asserts a non-null
 * value will fail for the right reason ("received null instead of expected
 * value"). The two end-to-end tests will fail because the parsed
 * `SvgText.style.letterSpacing` stays `null` instead of `5f`.
 */
class LetterSpacingParseTest {
    // =========================================================================
    // parseSvgLetterSpacing — pure coercion unit tests
    // =========================================================================

    @Test
    fun `normal maps to zero`() {
        val result = parseSvgLetterSpacing("normal")
        assertEquals(
            0f,
            result,
            "\"normal\" must coerce to 0f (the SVG initial/normal value); got $result",
        )
    }

    @Test
    fun `bare zero maps to zero`() {
        val result = parseSvgLetterSpacing("0")
        assertEquals(
            0f,
            result,
            "\"0\" (unitless) must coerce to 0f; got $result",
        )
    }

    @Test
    fun `positive unitless integer maps to itself in user units`() {
        val result = parseSvgLetterSpacing("3")
        assertEquals(
            3f,
            result,
            "\"3\" (unitless) must coerce to 3f user units; got $result",
        )
    }

    @Test
    fun `negative unitless integer is valid and maps to its negative user-unit value`() {
        // letter-spacing allows negative values per the SVG spec.
        val result = parseSvgLetterSpacing("-3")
        assertEquals(
            -3f,
            result,
            "\"-3\" (negative unitless) must coerce to -3f; got $result",
        )
    }

    @Test
    fun `one mm resolves to approximately 3 point 78 user units`() {
        // 1 mm at CSS 96 dpi = 96 / 25.4 ≈ 3.7795 user units.
        // The tolerance covers float arithmetic across platforms.
        val result = parseSvgLetterSpacing("1mm")
        val expected = 96f / 25.4f // ≈ 3.7795
        assertEquals(
            expected,
            result ?: Float.NaN,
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
        val result = parseSvgLetterSpacing("5%")
        assertEquals(
            0.8f,
            result ?: Float.NaN,
            absoluteTolerance = 0.01f,
            message = "\"5%\" must resolve to ≈0.8f (5/100 * 16, font-size base); got $result",
        )
    }

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgLetterSpacing("abc")
        assertNull(result, "\"abc\" is not a valid length; must return null; got $result")
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgLetterSpacing("")
        assertNull(result, "empty string must return null (unset); got $result")
    }

    @Test
    fun `whitespace-only input returns null`() {
        val result = parseSvgLetterSpacing("   ")
        assertNull(result, "whitespace-only string must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `letter-spacing presentation attribute on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" letter-spacing="5">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                5f,
                style.letterSpacing,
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
                parse(
                    """<svg><text x="0" y="0" style="letter-spacing:5">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                5f,
                style.letterSpacing,
                "style=\"letter-spacing:5\" must parse to 5f user units; " +
                    "got ${style.letterSpacing}",
            )
        }
}
