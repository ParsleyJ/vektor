package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.FontVariant
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgFontVariant
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `font-variant` coercion (TXT-6).
 *
 * Covers:
 * - Pure coercion via [parseSvgFontVariant] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #193 GREEN implements the real [parseSvgFontVariant].
 * The stub always returns `null`, so every test that asserts a non-null
 * value will fail for the right reason ("received null instead of expected
 * value"). The end-to-end tests will fail because the parsed
 * `SvgText.style.fontVariant` stays `null` instead of [FontVariant.SMALL_CAPS].
 */
class FontVariantParseTest {
    // =========================================================================
    // parseSvgFontVariant — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal keyword maps to NORMAL`() {
        val result = parseSvgFontVariant("normal")
        assertEquals(
            FontVariant.NORMAL,
            result,
            "\"normal\" must coerce to FontVariant.NORMAL; got $result",
        )
    }

    @Test
    fun `small-caps keyword maps to SMALL_CAPS`() {
        val result = parseSvgFontVariant("small-caps")
        assertEquals(
            FontVariant.SMALL_CAPS,
            result,
            "\"small-caps\" must coerce to FontVariant.SMALL_CAPS; got $result",
        )
    }

    // =========================================================================
    // parseSvgFontVariant — reject / unset cases
    // =========================================================================

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgFontVariant("unicase")
        assertNull(
            result,
            "\"unicase\" is not a valid v1 font-variant keyword; must return null; got $result",
        )
    }

    @Test
    fun `inherit returns null`() {
        val result = parseSvgFontVariant("inherit")
        assertNull(result, "\"inherit\" must return null (handled by cascade plumbing); got $result")
    }

    @Test
    fun `blank input returns null`() {
        val result = parseSvgFontVariant("")
        assertNull(result, "empty string must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `font-variant presentation attribute small-caps on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" font-variant="small-caps">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                FontVariant.SMALL_CAPS,
                style.fontVariant,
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
                parse(
                    """<svg><text x="0" y="0" style="font-variant:small-caps">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                FontVariant.SMALL_CAPS,
                style.fontVariant,
                "style=\"font-variant:small-caps\" must parse to FontVariant.SMALL_CAPS; " +
                    "got ${style.fontVariant}",
            )
        }
}
