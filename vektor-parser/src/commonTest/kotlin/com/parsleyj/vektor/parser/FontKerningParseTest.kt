package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.FontKerning
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontKerning
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `font-kerning` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgFontKerning] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class FontKerningParseTest {
    // =========================================================================
    // parseSvgFontKerning — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `auto keyword maps to AUTO`() {
        val result = parseSvgFontKerning(raw = "auto")
        assertEquals(
            expected = FontKerning.AUTO,
            actual = result,
            message = "\"auto\" must coerce to FontKerning.AUTO; got $result",
        )
    }

    @Test
    fun `normal keyword maps to NORMAL`() {
        val result = parseSvgFontKerning(raw = "normal")
        assertEquals(
            expected = FontKerning.NORMAL,
            actual = result,
            message = "\"normal\" must coerce to FontKerning.NORMAL; got $result",
        )
    }

    @Test
    fun `none keyword maps to NONE`() {
        val result = parseSvgFontKerning(raw = "none")
        assertEquals(
            expected = FontKerning.NONE,
            actual = result,
            message = "\"none\" must coerce to FontKerning.NONE; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontKerning — reject / unset cases
    // =========================================================================

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgFontKerning(raw = "always")
        assertNull(
            actual = result,
            message = "\"always\" is not a valid font-kerning keyword; must return null; got $result",
        )
    }

    @Test
    fun `inherit returns null`() {
        val result = parseSvgFontKerning(raw = "inherit")
        assertNull(actual = result, message = "\"inherit\" must return null (handled by cascade plumbing); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `font-kerning presentation attribute none on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" font-kerning="none">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = FontKerning.NONE,
                actual = style.fontKerning,
                message =
                    "presentation attribute font-kerning=\"none\" must parse to FontKerning.NONE; " +
                        "got ${style.fontKerning}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `font-kerning in style attribute none on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="font-kerning:none">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = FontKerning.NONE,
                actual = style.fontKerning,
                message =
                    "style=\"font-kerning:none\" must parse to FontKerning.NONE; " +
                        "got ${style.fontKerning}",
            )
        }
}
