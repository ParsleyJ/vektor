package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.FontStretch
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStretch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `font-stretch` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgFontStretch] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class FontStretchParseTest {
    // =========================================================================
    // parseSvgFontStretch — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal keyword maps to Normal`() {
        val result = parseSvgFontStretch(raw = "normal")
        assertIs<FontStretch.Normal>(
            value = result,
            message = "\"normal\" must coerce to FontStretch.Normal; got $result",
        )
    }

    @Test
    fun `extra-condensed keyword maps to ExtraCondensed`() {
        val result = parseSvgFontStretch(raw = "extra-condensed")
        assertIs<FontStretch.ExtraCondensed>(
            value = result,
            message = "\"extra-condensed\" must coerce to FontStretch.ExtraCondensed; got $result",
        )
    }

    @Test
    fun `condensed keyword maps to Condensed`() {
        val result = parseSvgFontStretch(raw = "condensed")
        assertIs<FontStretch.Condensed>(
            value = result,
            message = "\"condensed\" must coerce to FontStretch.Condensed; got $result",
        )
    }

    @Test
    fun `ultra-expanded keyword maps to UltraExpanded`() {
        val result = parseSvgFontStretch(raw = "ultra-expanded")
        assertIs<FontStretch.UltraExpanded>(
            value = result,
            message = "\"ultra-expanded\" must coerce to FontStretch.UltraExpanded; got $result",
        )
    }

    @Test
    fun `ultra-condensed keyword maps to UltraCondensed`() {
        val result = parseSvgFontStretch(raw = "ultra-condensed")
        assertIs<FontStretch.UltraCondensed>(
            value = result,
            message = "\"ultra-condensed\" must coerce to FontStretch.UltraCondensed; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontStretch — percentage coercion unit tests
    // =========================================================================

    @Test
    fun `50 percent maps to Percentage with fraction 0 point 5`() {
        val result = parseSvgFontStretch(raw = "50%")
        assertIs<FontStretch.Percentage>(
            value = result,
            message = "\"50%\" must coerce to FontStretch.Percentage; got $result",
        )
        assertEquals(
            expected = 0.5f,
            actual = result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"50%\" must yield Percentage(fraction=0.5f); got ${result.fraction}",
        )
    }

    @Test
    fun `negative percentage returns null - invalid per CSS`() {
        val result = parseSvgFontStretch(raw = "-10%")
        assertNull(
            actual = result,
            message = "\"-10%\" is a negative percentage and invalid per CSS; must return null; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontStretch — reject / unset cases
    // =========================================================================

    @Test
    fun `narrower keyword returns null - not a valid CSS Fonts value`() {
        val result = parseSvgFontStretch(raw = "narrower")
        assertNull(
            actual = result,
            message = "\"narrower\" is not a valid CSS Fonts Level 4 keyword; must return null; got $result",
        )
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgFontStretch(raw = "")
        assertNull(actual = result, message = "empty string must return null (unset); got $result")
    }

    @Test
    fun `inherit returns null`() {
        val result = parseSvgFontStretch(raw = "inherit")
        assertNull(actual = result, message = "\"inherit\" must return null (handled by cascade plumbing); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `font-stretch presentation attribute extra-condensed on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" font-stretch="extra-condensed">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertIs<FontStretch.ExtraCondensed>(
                value = style.fontStretch,
                message =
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
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="font-stretch:condensed">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertIs<FontStretch.Condensed>(
                value = style.fontStretch,
                message =
                    "style=\"font-stretch:condensed\" must parse to FontStretch.Condensed; " +
                        "got ${style.fontStretch}",
            )
        }
}
