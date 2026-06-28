package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.parser.internal.parseSvgIsolation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Parser tests for `isolation` coercion (PAI-7 #181).
 *
 * Covers:
 * - `auto` → [Isolation.AUTO]
 * - `isolate` → [Isolation.ISOLATE]
 * - Case-insensitivity.
 * - Rejection of blank / `inherit` / garbage → null.
 *
 * **Why tests fail at scaffold:**
 * [parseSvgIsolation] is stubbed to return `null` unconditionally, so every
 * test asserting a non-null [Isolation] value fails with "expected X but
 * got null". End-to-end CSS-only gating is in [MixBlendModeCoercionTest].
 */
class IsolationCoercionTest {
    // =========================================================================
    // parseSvgIsolation — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `auto maps to AUTO`() {
        val result = parseSvgIsolation("auto")
        assertEquals(
            Isolation.AUTO,
            result,
            "\"auto\" must coerce to Isolation.AUTO; got $result",
        )
    }

    @Test
    fun `isolate maps to ISOLATE`() {
        val result = parseSvgIsolation("isolate")
        assertEquals(
            Isolation.ISOLATE,
            result,
            "\"isolate\" must coerce to Isolation.ISOLATE; got $result",
        )
    }

    @Test
    fun `ISOLATE uppercase is case insensitive`() {
        val result = parseSvgIsolation("ISOLATE")
        assertEquals(
            Isolation.ISOLATE,
            result,
            "\"ISOLATE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgIsolation("")
        assertNull(
            result,
            "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgIsolation("inherit")
        assertNull(
            result,
            "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgIsolation("never")
        assertNull(
            result,
            "\"never\" is not a valid isolation keyword and must return null; got $result",
        )
    }
}
