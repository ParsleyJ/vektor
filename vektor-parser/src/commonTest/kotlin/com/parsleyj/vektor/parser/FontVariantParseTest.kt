package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.FontVariant
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontVariant
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `font-variant` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgFontVariant] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class FontVariantParseTest {
    // =========================================================================
    // parseSvgFontVariant — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal keyword maps to NORMAL`() {
        val result = parseSvgFontVariant(raw = "normal")
        assertEquals(
            expected = FontVariant.NORMAL,
            actual = result,
            message = "\"normal\" must coerce to FontVariant.NORMAL; got $result",
        )
    }

    @Test
    fun `small-caps keyword maps to SMALL_CAPS`() {
        val result = parseSvgFontVariant(raw = "small-caps")
        assertEquals(
            expected = FontVariant.SMALL_CAPS,
            actual = result,
            message = "\"small-caps\" must coerce to FontVariant.SMALL_CAPS; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontVariant — reject / unset cases
    // =========================================================================

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgFontVariant(raw = "unicase")
        assertNull(
            actual = result,
            message = "\"unicase\" is not a valid font-variant keyword; must return null; got $result",
        )
    }

    @Test
    fun `inherit returns null`() {
        val result = parseSvgFontVariant(raw = "inherit")
        assertNull(actual = result, message = "\"inherit\" must return null (handled by cascade plumbing); got $result")
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgFontVariant(raw = "")
        assertNull(actual = result, message = "empty string must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `font-variant presentation attribute small-caps on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" font-variant="small-caps">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = FontVariant.SMALL_CAPS,
                actual = style.fontVariant,
                message =
                    "presentation attribute font-variant=\"small-caps\" must parse to " +
                        "FontVariant.SMALL_CAPS; got ${style.fontVariant}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `font-variant in style attribute small-caps on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="font-variant:small-caps">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = FontVariant.SMALL_CAPS,
                actual = style.fontVariant,
                message =
                    "style=\"font-variant:small-caps\" must parse to FontVariant.SMALL_CAPS; " +
                        "got ${style.fontVariant}",
            )
        }
}
