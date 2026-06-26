package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.UnicodeBidi
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgUnicodeBidi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `unicode-bidi` coercion (TXT-3 #190).
 *
 * Covers:
 * - Pure coercion via [parseSvgUnicodeBidi] for the v1-honored subset.
 * - Deferred keywords (`isolate`, `isolate-override`, `plaintext`) → null.
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 * - End-to-end round-trip through [parse] for a presentation attribute.
 *
 * **Why tests fail at scaffold:**
 * [parseSvgUnicodeBidi] is stubbed to return `null` unconditionally, so every
 * test that asserts a non-null [UnicodeBidi] value fails with
 * "expected X but got null". The end-to-end test fails for the same reason.
 */
class UnicodeBidiParseTest {
    // =========================================================================
    // parseSvgUnicodeBidi — keyword coercion unit tests (v1-honored subset)
    // =========================================================================

    @Test
    fun `normal maps to NORMAL`() {
        val result = parseSvgUnicodeBidi("normal")
        assertEquals(
            UnicodeBidi.NORMAL,
            result,
            "\"normal\" must coerce to UnicodeBidi.NORMAL; got $result",
        )
    }

    @Test
    fun `embed maps to EMBED`() {
        val result = parseSvgUnicodeBidi("embed")
        assertEquals(
            UnicodeBidi.EMBED,
            result,
            "\"embed\" must coerce to UnicodeBidi.EMBED; got $result",
        )
    }

    @Test
    fun `bidi-override maps to BIDI_OVERRIDE`() {
        val result = parseSvgUnicodeBidi("bidi-override")
        assertEquals(
            UnicodeBidi.BIDI_OVERRIDE,
            result,
            "\"bidi-override\" must coerce to UnicodeBidi.BIDI_OVERRIDE; got $result",
        )
    }

    @Test
    fun `BIDI-OVERRIDE uppercase is case insensitive`() {
        val result = parseSvgUnicodeBidi("BIDI-OVERRIDE")
        assertEquals(
            UnicodeBidi.BIDI_OVERRIDE,
            result,
            "\"BIDI-OVERRIDE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Deferred keywords — map to null (treated as unset in v1)
    // =========================================================================

    @Test
    fun `isolate yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi("isolate")
        assertNull(
            result,
            "\"isolate\" is deferred in v1 and must return null (treated as unset → NORMAL); got $result",
        )
    }

    @Test
    fun `isolate-override yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi("isolate-override")
        assertNull(
            result,
            "\"isolate-override\" is deferred in v1 and must return null; got $result",
        )
    }

    @Test
    fun `plaintext yields null as it is a deferred keyword`() {
        val result = parseSvgUnicodeBidi("plaintext")
        assertNull(
            result,
            "\"plaintext\" is deferred in v1 and must return null; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgUnicodeBidi("")
        assertNull(
            result,
            "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgUnicodeBidi("inherit")
        assertNull(
            result,
            "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgUnicodeBidi("always-ltr")
        assertNull(
            result,
            "\"always-ltr\" is not a valid unicode-bidi keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `unicode-bidi presentation attribute bidi-override on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" unicode-bidi="bidi-override">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertEquals(
                UnicodeBidi.BIDI_OVERRIDE,
                style.unicodeBidi,
                "presentation attribute unicode-bidi=\"bidi-override\" must parse to " +
                    "UnicodeBidi.BIDI_OVERRIDE; got ${style.unicodeBidi}",
            )
        }
}
