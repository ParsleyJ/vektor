package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Characterization pins for [parseSvgLength] — the internal `<length>`
 * coercion in `AttributeCoercion.kt`. These tests PASS against the
 * current code and lock its behaviour across hoisting the per-call unit list into a
 * file-level `LENGTH_UNITS` constant.
 *
 * They exercise the internal coercion seam directly (same Gradle
 * module, so `internal` declarations are visible to `commonTest` —
 * the same pattern [StyleParserTest] uses for `parseLengthInUserUnits`). Each
 * test asserts the full [Length] (value + [LengthUnit]) so any drift in
 * the suffix table, its iteration order, or the numeric/fallback
 * branches is caught.
 *
 * Coverage: every one of the nine suffix entries in the unit table
 * (`%`, `px`, `pt`, `pc`, `mm`, `cm`, `in`, `em`, `ex`), the bare-number
 * USER fallback, the first-`endsWith`-match-wins ordering semantics, and
 * the empty / malformed null branches.
 */
class AttributeCoercionLengthTest {
    // =========================================================================
    // One pin per LENGTH_UNITS suffix entry (value + unit asserted in full)
    // =========================================================================

    @Test
    fun `percent suffix parses to a PERCENT length`() {
        assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = parseSvgLength(raw = "10%"))
    }

    /** @covers SVG11.7.10.01 */
    @Test
    fun `px suffix parses to a PX length`() {
        assertEquals(expected = Length(value = 20f, unit = LengthUnit.PX), actual = parseSvgLength(raw = "20px"))
    }

    @Test
    fun `pt suffix parses to a PT length`() {
        assertEquals(expected = Length(value = 12f, unit = LengthUnit.PT), actual = parseSvgLength(raw = "12pt"))
    }

    @Test
    fun `pc suffix parses to a PC length`() {
        assertEquals(expected = Length(value = 3f, unit = LengthUnit.PC), actual = parseSvgLength(raw = "3pc"))
    }

    @Test
    fun `mm suffix parses to an MM length`() {
        assertEquals(expected = Length(value = 5f, unit = LengthUnit.MM), actual = parseSvgLength(raw = "5mm"))
    }

    @Test
    fun `cm suffix parses to a CM length`() {
        assertEquals(expected = Length(value = 2f, unit = LengthUnit.CM), actual = parseSvgLength(raw = "2cm"))
    }

    @Test
    fun `in suffix parses to an IN length`() {
        assertEquals(expected = Length(value = 1f, unit = LengthUnit.IN), actual = parseSvgLength(raw = "1in"))
    }

    @Test
    fun `em suffix parses to an EM length`() {
        assertEquals(expected = Length(value = 4f, unit = LengthUnit.EM), actual = parseSvgLength(raw = "4em"))
    }

    @Test
    fun `ex suffix parses to an EX length`() {
        assertEquals(expected = Length(value = 6f, unit = LengthUnit.EX), actual = parseSvgLength(raw = "6ex"))
    }

    // =========================================================================
    // Bare-number USER fallback (no suffix matched)
    // =========================================================================

    /** @covers SVG11.7.10.02 */
    @Test
    fun `bare number with no suffix is a USER length`() {
        assertEquals(expected = Length(value = 42f, unit = LengthUnit.USER), actual = parseSvgLength(raw = "42"))
    }

    @Test
    fun `bare zero is a USER length`() {
        assertEquals(expected = Length(value = 0f, unit = LengthUnit.USER), actual = parseSvgLength(raw = "0"))
    }

    @Test
    fun `negative decimal bare number is a USER length`() {
        assertEquals(expected = Length(value = -1.5f, unit = LengthUnit.USER), actual = parseSvgLength(raw = "-1.5"))
    }

    // =========================================================================
    // Value-parsing nuances inside a matched suffix branch
    // =========================================================================

    @Test
    fun `negative value with a unit suffix is preserved`() {
        assertEquals(expected = Length(value = -3.5f, unit = LengthUnit.PX), actual = parseSvgLength(raw = "-3.5px"))
    }

    @Test
    fun `whitespace between the number and the unit is not a length`() {
        assertNull(actual = parseSvgLength(raw = "8 pt"))
    }

    @Test
    fun `surrounding whitespace is trimmed before matching`() {
        assertEquals(expected = Length(value = 7f, unit = LengthUnit.CM), actual = parseSvgLength(raw = "  7cm  "))
    }

    // =========================================================================
    // first-endsWith-match-wins ordering semantics
    // =========================================================================

    @Test
    fun `value ending in a unit suffix but with non-numeric body returns null`() {
        // "5min" endsWith "in" -> the IN branch fires first, dropLast("in")
        // leaves "5m", which is not a number -> null. This pins that the
        // loop commits to the first endsWith match (does not fall through
        // to the bare-number branch) and that order is load-bearing.
        assertNull(actual = parseSvgLength(raw = "5min"))
    }

    @Test
    fun `a unit-only string with no numeric body returns null`() {
        // "px" endsWith "px" -> dropLast leaves "" -> not a number -> null.
        assertNull(actual = parseSvgLength(raw = "px"))
    }

    // =========================================================================
    // empty and malformed input -> null
    // =========================================================================

    @Test
    fun `empty string returns null`() {
        assertNull(actual = parseSvgLength(raw = ""))
    }

    @Test
    fun `blank whitespace-only string returns null`() {
        assertNull(actual = parseSvgLength(raw = "   "))
    }

    @Test
    fun `non-numeric garbage with no known suffix returns null`() {
        assertNull(actual = parseSvgLength(raw = "abc"))
    }

    @Test
    fun `an unknown unit suffix returns null`() {
        // "10vh" matches no table suffix; "10vh" is not a bare number -> null.
        assertNull(actual = parseSvgLength(raw = "10vh"))
    }

    // =========================================================================
    // Sanity: a successfully parsed length unwraps to the expected fields
    // (guards against any future structural drift in Length).
    // =========================================================================

    @Test
    fun `parsed length exposes the authored value and unit`() {
        val length = parseSvgLength(raw = "15.5mm").let(block = ::assertNotNull)
        assertEquals(expected = 15.5f, actual = length.value)
        assertEquals(expected = LengthUnit.MM, actual = length.unit)
    }
}
