package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgIsolation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Parser tests for `isolation` coercion.
 *
 * Covers:
 * - `auto` → [Isolation.AUTO]
 * - `isolate` → [Isolation.ISOLATE]
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 *
 * End-to-end CSS-only gating is in [MixBlendModeCoercionTest].
 */
class IsolationCoercionTest {
    // =========================================================================
    // parseSvgIsolation — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `auto maps to AUTO`() {
        val result = parseSvgIsolation(raw = "auto")
        assertEquals(
            expected = Isolation.AUTO,
            actual = result,
            message = "\"auto\" must coerce to Isolation.AUTO; got $result",
        )
    }

    @Test
    fun `isolate maps to ISOLATE`() {
        val result = parseSvgIsolation(raw = "isolate")
        assertEquals(
            expected = Isolation.ISOLATE,
            actual = result,
            message = "\"isolate\" must coerce to Isolation.ISOLATE; got $result",
        )
    }

    @Test
    fun `ISOLATE uppercase is case insensitive`() {
        val result = parseSvgIsolation(raw = "ISOLATE")
        assertEquals(
            expected = Isolation.ISOLATE,
            actual = result,
            message = "\"ISOLATE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgIsolation(raw = "")
        assertNull(
            actual = result,
            message = "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgIsolation(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgIsolation(raw = "never")
        assertNull(
            actual = result,
            message = "\"never\" is not a valid isolation keyword and must return null; got $result",
        )
    }
}
