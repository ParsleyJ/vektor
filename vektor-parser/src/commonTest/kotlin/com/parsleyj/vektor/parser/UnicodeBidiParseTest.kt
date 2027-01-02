package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.UnicodeBidi
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgUnicodeBidi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `unicode-bidi` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgUnicodeBidi] for the supported subset.
 * - Deferred keywords (`isolate`, `isolate-override`, `plaintext`) → null.
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 * - End-to-end round-trip through [parse] for a presentation attribute.
 */
class UnicodeBidiParseTest {
    // =========================================================================
    // parseSvgUnicodeBidi — keyword coercion unit tests (supported subset)
    // =========================================================================

    @Test
    fun `normal maps to NORMAL`() {
        val result = parseSvgUnicodeBidi(raw = "normal")
        assertEquals(
            expected = UnicodeBidi.NORMAL,
            actual = result,
            message = "\"normal\" must coerce to UnicodeBidi.NORMAL; got $result",
        )
    }

    @Test
    fun `embed maps to EMBED`() {
        val result = parseSvgUnicodeBidi(raw = "embed")
        assertEquals(
            expected = UnicodeBidi.EMBED,
            actual = result,
            message = "\"embed\" must coerce to UnicodeBidi.EMBED; got $result",
        )
    }

    @Test
    fun `bidi-override maps to BIDI_OVERRIDE`() {
        val result = parseSvgUnicodeBidi(raw = "bidi-override")
        assertEquals(
            expected = UnicodeBidi.BIDI_OVERRIDE,
            actual = result,
            message = "\"bidi-override\" must coerce to UnicodeBidi.BIDI_OVERRIDE; got $result",
        )
    }

    @Test
    fun `BIDI-OVERRIDE uppercase is case insensitive`() {
        val result = parseSvgUnicodeBidi(raw = "BIDI-OVERRIDE")
        assertEquals(
            expected = UnicodeBidi.BIDI_OVERRIDE,
            actual = result,
            message = "\"BIDI-OVERRIDE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Deferred keywords — map to null (treated as unset)
    // =========================================================================

    @Test
    fun `isolate yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi(raw = "isolate")
        assertNull(
            actual = result,
            message = "\"isolate\" is deferred and must return null (treated as unset → NORMAL); got $result",
        )
    }

    @Test
    fun `isolate-override yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi(raw = "isolate-override")
        assertNull(
            actual = result,
            message = "\"isolate-override\" is deferred and must return null; got $result",
        )
    }

    @Test
    fun `plaintext yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi(raw = "plaintext")
        assertNull(
            actual = result,
            message = "\"plaintext\" is deferred and must return null; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgUnicodeBidi(raw = "")
        assertNull(
            actual = result,
            message = "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgUnicodeBidi(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgUnicodeBidi(raw = "always-ltr")
        assertNull(
            actual = result,
            message = "\"always-ltr\" is not a valid unicode-bidi keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `unicode-bidi presentation attribute bidi-override on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" unicode-bidi="bidi-override">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = UnicodeBidi.BIDI_OVERRIDE,
                actual = style.unicodeBidi,
                message =
                    "presentation attribute unicode-bidi=\"bidi-override\" must parse to " +
                        "UnicodeBidi.BIDI_OVERRIDE; got ${style.unicodeBidi}",
            )
        }
}
