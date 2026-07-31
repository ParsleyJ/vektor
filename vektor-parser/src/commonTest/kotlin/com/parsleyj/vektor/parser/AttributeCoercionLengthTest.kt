package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.parser.internal.parseSvgLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Characterization pins for [parseSvgLength] — the internal `<length>`
 * coercion in `AttributeCoercion.kt`. These tests PASS against the
 * current code and lock its behaviour through issue #37, whose only
 * behaviour-relevant move is hoisting the per-call unit list into a
 * file-level `LENGTH_UNITS` constant.
 *
 * They exercise the internal coercion seam directly (same Gradle
 * module, so `internal` declarations are visible to `commonTest` —
 * the same pattern [StyleParserTest] uses for `parseSvgNumber`). Each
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
        assertEquals(Length(10f, LengthUnit.PERCENT), parseSvgLength("10%"))
    }

    /** @covers SVG11.7.10.01 */
    @Test
    fun `px suffix parses to a PX length`() {
        assertEquals(Length(20f, LengthUnit.PX), parseSvgLength("20px"))
    }

    @Test
    fun `pt suffix parses to a PT length`() {
        assertEquals(Length(12f, LengthUnit.PT), parseSvgLength("12pt"))
    }

    @Test
    fun `pc suffix parses to a PC length`() {
        assertEquals(Length(3f, LengthUnit.PC), parseSvgLength("3pc"))
    }

    @Test
    fun `mm suffix parses to an MM length`() {
        assertEquals(Length(5f, LengthUnit.MM), parseSvgLength("5mm"))
    }

    @Test
    fun `cm suffix parses to a CM length`() {
        assertEquals(Length(2f, LengthUnit.CM), parseSvgLength("2cm"))
    }

    @Test
    fun `in suffix parses to an IN length`() {
        assertEquals(Length(1f, LengthUnit.IN), parseSvgLength("1in"))
    }

    @Test
    fun `em suffix parses to an EM length`() {
        assertEquals(Length(4f, LengthUnit.EM), parseSvgLength("4em"))
    }

    @Test
    fun `ex suffix parses to an EX length`() {
        assertEquals(Length(6f, LengthUnit.EX), parseSvgLength("6ex"))
    }

    // =========================================================================
    // Bare-number USER fallback (no suffix matched)
    // =========================================================================

    /** @covers SVG11.7.10.02 */
    @Test
    fun `bare number with no suffix is a USER length`() {
        assertEquals(Length(42f, LengthUnit.USER), parseSvgLength("42"))
    }

    @Test
    fun `bare zero is a USER length`() {
        assertEquals(Length(0f, LengthUnit.USER), parseSvgLength("0"))
    }

    @Test
    fun `negative decimal bare number is a USER length`() {
        assertEquals(Length(-1.5f, LengthUnit.USER), parseSvgLength("-1.5"))
    }

    // =========================================================================
    // Value-parsing nuances inside a matched suffix branch
    // =========================================================================

    @Test
    fun `negative value with a unit suffix is preserved`() {
        assertEquals(Length(-3.5f, LengthUnit.PX), parseSvgLength("-3.5px"))
    }

    @Test
    fun `whitespace between the number and the unit is tolerated`() {
        // The matched-suffix branch re-trims after dropLast(suffix.length),
        // so a space before the unit still parses.
        assertEquals(Length(8f, LengthUnit.PT), parseSvgLength("8 pt"))
    }

    @Test
    fun `surrounding whitespace is trimmed before matching`() {
        assertEquals(Length(7f, LengthUnit.CM), parseSvgLength("  7cm  "))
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
        assertNull(parseSvgLength("5min"))
    }

    @Test
    fun `a unit-only string with no numeric body returns null`() {
        // "px" endsWith "px" -> dropLast leaves "" -> not a number -> null.
        assertNull(parseSvgLength("px"))
    }

    // =========================================================================
    // empty and malformed input -> null
    // =========================================================================

    @Test
    fun `empty string returns null`() {
        assertNull(parseSvgLength(""))
    }

    @Test
    fun `blank whitespace-only string returns null`() {
        assertNull(parseSvgLength("   "))
    }

    @Test
    fun `non-numeric garbage with no known suffix returns null`() {
        assertNull(parseSvgLength("abc"))
    }

    @Test
    fun `an unknown unit suffix returns null`() {
        // "10vh" matches no table suffix; "10vh" is not a bare number -> null.
        assertNull(parseSvgLength("10vh"))
    }

    // =========================================================================
    // Sanity: a successfully parsed length unwraps to the expected fields
    // (guards against any future structural drift in Length).
    // =========================================================================

    @Test
    fun `parsed length exposes the authored value and unit`() {
        val length = parseSvgLength("15.5mm").let(::assertNotNull)
        assertEquals(15.5f, length.value)
        assertEquals(LengthUnit.MM, length.unit)
    }
}
