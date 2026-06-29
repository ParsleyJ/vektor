package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.parser.internal.parseSvgAngle
import com.parsleyj.vektor.parser.internal.parseSvgOrient
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Unit tests for [parseSvgAngle] and [parseSvgOrient] (PAI-9 #185), Increment 1.
 *
 * Both functions are TODO stubs throwing [NotImplementedError], so every test
 * here is RED. GREEN implements the unit-suffix detection + conversion and the
 * `auto`/`auto-start-reverse`/angle keyword dispatch.
 *
 * Angle conversion expectations:
 * - bare number / `deg` suffix → value as-is
 * - `rad` → value × (180 / π)
 * - `grad` → value × 0.9
 * - `turn` → value × 360
 * - negative values: sign preserved
 * - unrecognised unit or non-numeric → `null`
 *
 * The `.let(::assertNotNull)` pattern is used to unwrap `Float?` before passing
 * to `assertEquals` with `absoluteTolerance` (which requires a non-nullable `Float`).
 */
class AttributeCoercionAngleTest {
    // =========================================================================
    // parseSvgAngle — unit conversion (all RED: stub throws NotImplementedError)
    // =========================================================================

    @Test
    fun `parseSvgAngle bare number parses to that degree value`() {
        val result = parseSvgAngle("45").let(::assertNotNull)
        assertEquals(45f, result, absoluteTolerance = 0.001f, message = "bare '45' must be 45 degrees; got $result")
    }

    @Test
    fun `parseSvgAngle deg suffix parses to that degree value`() {
        val result = parseSvgAngle("45deg").let(::assertNotNull)
        assertEquals(45f, result, absoluteTolerance = 0.001f, message = "'45deg' must be 45 degrees; got $result")
    }

    @Test
    fun `parseSvgAngle rad suffix converts radians to degrees`() {
        val result = parseSvgAngle("1.5rad").let(::assertNotNull)
        val expected = (1.5f * 180f / PI).toFloat()
        assertEquals(
            expected,
            result,
            absoluteTolerance = 0.01f,
            message = "1.5rad must convert to ~$expected degrees (1.5 × 180/π); got $result",
        )
    }

    @Test
    fun `parseSvgAngle grad suffix converts gradians to degrees`() {
        val result = parseSvgAngle("40grad").let(::assertNotNull)
        assertEquals(36f, result, absoluteTolerance = 0.001f, message = "40grad must be 36 degrees (40 × 0.9); got $result")
    }

    @Test
    fun `parseSvgAngle turn suffix converts turns to degrees`() {
        val result = parseSvgAngle("0.25turn").let(::assertNotNull)
        assertEquals(90f, result, absoluteTolerance = 0.001f, message = "0.25turn must be 90 degrees (0.25 × 360); got $result")
    }

    @Test
    fun `parseSvgAngle negative bare number preserves sign`() {
        val result = parseSvgAngle("-45").let(::assertNotNull)
        assertEquals(-45f, result, absoluteTolerance = 0.001f, message = "'-45' must be -45 degrees; got $result")
    }

    @Test
    fun `parseSvgAngle non-numeric garbage returns null`() {
        val result = parseSvgAngle("auto")
        assertNull(result, "parseSvgAngle(\"auto\") must return null for a non-numeric token; got $result")
    }

    @Test
    fun `parseSvgAngle unknown unit returns null`() {
        val result = parseSvgAngle("45rx")
        assertNull(result, "parseSvgAngle(\"45rx\") must return null for an unknown unit; got $result")
    }

    // =========================================================================
    // parseSvgOrient — keyword + angle dispatch (all RED: stub throws NotImplementedError)
    // =========================================================================

    @Test
    fun `parseSvgOrient auto returns Auto`() {
        val result = parseSvgOrient("auto")
        assertIs<MarkerOrient.Auto>(
            result,
            "parseSvgOrient(\"auto\") must return MarkerOrient.Auto; got $result",
        )
    }

    @Test
    fun `parseSvgOrient auto-start-reverse returns AutoStartReverse`() {
        val result = parseSvgOrient("auto-start-reverse")
        assertIs<MarkerOrient.AutoStartReverse>(
            result,
            "parseSvgOrient(\"auto-start-reverse\") must return MarkerOrient.AutoStartReverse; got $result",
        )
    }

    @Test
    fun `parseSvgOrient degree angle returns Angle with degrees`() {
        val result = parseSvgOrient("30deg")
        val angle =
            assertIs<MarkerOrient.Angle>(
                result,
                "parseSvgOrient(\"30deg\") must return MarkerOrient.Angle; got $result",
            )
        assertEquals(
            30f,
            angle.degrees,
            absoluteTolerance = 0.001f,
            message = "angle must be 30 degrees; got ${angle.degrees}",
        )
    }

    @Test
    fun `parseSvgOrient garbage returns null`() {
        val result = parseSvgOrient("bogus")
        assertNull(result, "parseSvgOrient(\"bogus\") must return null for unrecognised input; got $result")
    }
}
