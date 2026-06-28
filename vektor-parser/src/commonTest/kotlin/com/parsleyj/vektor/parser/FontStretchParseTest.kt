package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgFontStretch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `font-stretch` coercion (TXT-6).
 *
 * Covers:
 * - Pure coercion via [parseSvgFontStretch] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #193 GREEN implements the real [parseSvgFontStretch].
 * The stub always returns `null`, so every test that asserts a non-null
 * value will fail for the right reason ("received null instead of expected
 * value"). The end-to-end tests will fail because the parsed
 * `SvgText.style.fontStretch` stays `null` instead of the expected value.
 */
class FontStretchParseTest {
    // =========================================================================
    // parseSvgFontStretch — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal keyword maps to Normal`() {
        val result = parseSvgFontStretch("normal")
        assertIs<FontStretch.Normal>(
            result,
            "\"normal\" must coerce to FontStretch.Normal; got $result",
        )
    }

    @Test
    fun `extra-condensed keyword maps to ExtraCondensed`() {
        val result = parseSvgFontStretch("extra-condensed")
        assertIs<FontStretch.ExtraCondensed>(
            result,
            "\"extra-condensed\" must coerce to FontStretch.ExtraCondensed; got $result",
        )
    }

    @Test
    fun `condensed keyword maps to Condensed`() {
        val result = parseSvgFontStretch("condensed")
        assertIs<FontStretch.Condensed>(
            result,
            "\"condensed\" must coerce to FontStretch.Condensed; got $result",
        )
    }

    @Test
    fun `ultra-expanded keyword maps to UltraExpanded`() {
        val result = parseSvgFontStretch("ultra-expanded")
        assertIs<FontStretch.UltraExpanded>(
            result,
            "\"ultra-expanded\" must coerce to FontStretch.UltraExpanded; got $result",
        )
    }

    @Test
    fun `ultra-condensed keyword maps to UltraCondensed`() {
        val result = parseSvgFontStretch("ultra-condensed")
        assertIs<FontStretch.UltraCondensed>(
            result,
            "\"ultra-condensed\" must coerce to FontStretch.UltraCondensed; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontStretch — percentage coercion unit tests
    // =========================================================================

    @Test
    fun `50 percent maps to Percentage with fraction 0 point 5`() {
        val result = parseSvgFontStretch("50%")
        assertIs<FontStretch.Percentage>(
            result,
            "\"50%\" must coerce to FontStretch.Percentage; got $result",
        )
        assertEquals(
            0.5f,
            result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"50%\" must yield Percentage(fraction=0.5f); got ${result.fraction}",
        )
    }

    @Test
    fun `negative percentage returns null - invalid per CSS`() {
        val result = parseSvgFontStretch("-10%")
        assertNull(
            result,
            "\"-10%\" is a negative percentage and invalid per CSS; must return null; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontStretch — reject / unset cases
    // =========================================================================

    @Test
    fun `narrower keyword returns null - not a valid CSS Fonts value`() {
        val result = parseSvgFontStretch("narrower")
        assertNull(
            result,
            "\"narrower\" is not a valid CSS Fonts Level 4 keyword; must return null; got $result",
        )
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgFontStretch("")
        assertNull(result, "empty string must return null (unset); got $result")
    }

    @Test
    fun `inherit returns null`() {
        val result = parseSvgFontStretch("inherit")
        assertNull(result, "\"inherit\" must return null (handled by cascade plumbing); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `font-stretch presentation attribute extra-condensed on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" font-stretch="extra-condensed">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertIs<FontStretch.ExtraCondensed>(
                style.fontStretch,
                "presentation attribute font-stretch=\"extra-condensed\" must parse to " +
                    "FontStretch.ExtraCondensed; got ${style.fontStretch}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `font-stretch in style attribute condensed on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" style="font-stretch:condensed">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertIs<FontStretch.Condensed>(
                style.fontStretch,
                "style=\"font-stretch:condensed\" must parse to FontStretch.Condensed; " +
                    "got ${style.fontStretch}",
            )
        }
}
