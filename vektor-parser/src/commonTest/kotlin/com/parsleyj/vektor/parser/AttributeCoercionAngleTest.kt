package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAngle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOrient
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Unit tests for [parseSvgAngle] and [parseSvgOrient].
 *
 * Between them they cover unit-suffix detection + conversion and the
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
    // parseSvgAngle — unit conversion
    // =========================================================================

    @Test
    fun `parseSvgAngle bare number parses to that degree value`() {
        val result = parseSvgAngle(raw = "45").let(block = ::assertNotNull)
        assertEquals(
            expected = 45f,
            actual = result,
            absoluteTolerance = 0.001f,
            message = "bare '45' must be 45 degrees; got $result",
        )
    }

    @Test
    fun `parseSvgAngle deg suffix parses to that degree value`() {
        val result = parseSvgAngle(raw = "45deg").let(block = ::assertNotNull)
        assertEquals(
            expected = 45f,
            actual = result,
            absoluteTolerance = 0.001f,
            message = "'45deg' must be 45 degrees; got $result",
        )
    }

    @Test
    fun `parseSvgAngle rad suffix converts radians to degrees`() {
        val result = parseSvgAngle(raw = "1.5rad").let(block = ::assertNotNull)
        val expected = (1.5f * 180f / PI).toFloat()
        assertEquals(
            expected = expected,
            actual = result,
            absoluteTolerance = 0.01f,
            message = "1.5rad must convert to ~$expected degrees (1.5 × 180/π); got $result",
        )
    }

    @Test
    fun `parseSvgAngle grad suffix converts gradians to degrees`() {
        val result = parseSvgAngle(raw = "40grad").let(block = ::assertNotNull)
        assertEquals(
            expected = 36f,
            actual = result,
            absoluteTolerance = 0.001f,
            message = "40grad must be 36 degrees (40 × 0.9); got $result",
        )
    }

    @Test
    fun `parseSvgAngle turn suffix converts turns to degrees`() {
        val result = parseSvgAngle(raw = "0.25turn").let(block = ::assertNotNull)
        assertEquals(
            expected = 90f,
            actual = result,
            absoluteTolerance = 0.001f,
            message = "0.25turn must be 90 degrees (0.25 × 360); got $result",
        )
    }

    @Test
    fun `parseSvgAngle negative bare number preserves sign`() {
        val result = parseSvgAngle(raw = "-45").let(block = ::assertNotNull)
        assertEquals(
            expected = -45f,
            actual = result,
            absoluteTolerance = 0.001f,
            message = "'-45' must be -45 degrees; got $result",
        )
    }

    @Test
    fun `parseSvgAngle non-numeric garbage returns null`() {
        val result = parseSvgAngle(raw = "auto")
        assertNull(
            actual = result,
            message = "parseSvgAngle(\"auto\") must return null for a non-numeric token; got $result",
        )
    }

    @Test
    fun `parseSvgAngle unknown unit returns null`() {
        val result = parseSvgAngle(raw = "45rx")
        assertNull(
            actual = result,
            message = "parseSvgAngle(\"45rx\") must return null for an unknown unit; got $result",
        )
    }

    // =========================================================================
    // parseSvgOrient — keyword + angle dispatch
    // =========================================================================

    @Test
    fun `parseSvgOrient auto returns Auto`() {
        val result = parseSvgOrient(raw = "auto")
        assertIs<MarkerOrient.Auto>(
            value = result,
            message = "parseSvgOrient(\"auto\") must return MarkerOrient.Auto; got $result",
        )
    }

    @Test
    fun `parseSvgOrient auto-start-reverse returns AutoStartReverse`() {
        val result = parseSvgOrient(raw = "auto-start-reverse")
        assertIs<MarkerOrient.AutoStartReverse>(
            value = result,
            message = "parseSvgOrient(\"auto-start-reverse\") must return MarkerOrient.AutoStartReverse; got $result",
        )
    }

    @Test
    fun `parseSvgOrient degree angle returns Angle with degrees`() {
        val result = parseSvgOrient(raw = "30deg")
        val angle =
            assertIs<MarkerOrient.Angle>(
                value = result,
                message = "parseSvgOrient(\"30deg\") must return MarkerOrient.Angle; got $result",
            )
        assertEquals(
            expected = 30f,
            actual = angle.degrees,
            absoluteTolerance = 0.001f,
            message = "angle must be 30 degrees; got ${angle.degrees}",
        )
    }

    @Test
    fun `parseSvgOrient garbage returns null`() {
        val result = parseSvgOrient(raw = "bogus")
        assertNull(
            actual = result,
            message = "parseSvgOrient(\"bogus\") must return null for unrecognised input; got $result",
        )
    }
}
