package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * RED-phase tests for [orientAngleDegrees].
 *
 * All tests FAIL against the current `TODO("GREEN #185")` stub — they throw
 * [NotImplementedError]. They specify the SVG §11.6.2 marker-orientation
 * algorithm for the GREEN phase implementor.
 *
 * Angle-comparison convention:
 *   Angles are normalized to [0°, 360°) via [normalizeAngle] before
 *   comparison, so −180° and 180° are equivalent, and the tolerance
 *   [ANGLE_EPSILON] is 0.01°.
 *
 * Direction convention:
 *   [MarkerVertex.inDir] and [MarkerVertex.outDir] are raw (un-normalized)
 *   vectors; [orientAngleDegrees] must normalize them internally before
 *   applying atan2.
 */
class MarkerOrientTest {
    // ─────────────────────────────────────────────────────────────────────────
    // O7  Fixed angle wins regardless of vertex tangents and placement
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees fixed angle 30 at START returns 30`() {
        // Explicit angle always wins; the vertex tangents and placement are irrelevant.
        val v = MarkerVertex(point = Point(0f, 0f), inDir = Point(0f, 0f), outDir = Point(1f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.START, MarkerOrient.Angle(30f))
        assertAngleCloseTo(30f, angle, "fixed Angle(30) at START")
    }

    @Test
    fun `orientAngleDegrees fixed angle 0 at MID returns 0`() {
        val v = MarkerVertex(point = Point(5f, 5f), inDir = Point(1f, 0f), outDir = Point(0f, 1f))
        val angle = orientAngleDegrees(v, MarkerPlacement.MID, MarkerOrient.Angle(0f))
        assertAngleCloseTo(0f, angle, "fixed Angle(0) at MID")
    }

    @Test
    fun `orientAngleDegrees fixed angle 270 at END returns 270`() {
        val v = MarkerVertex(point = Point(10f, 0f), inDir = Point(1f, 0f), outDir = Point(0f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.END, MarkerOrient.Angle(270f))
        assertAngleCloseTo(270f, angle, "fixed Angle(270) at END")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O8  Auto at START — uses outDir only
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees Auto START outDir pointing right gives 0 degrees`() {
        val v = MarkerVertex(point = Point(0f, 0f), inDir = Point(0f, 0f), outDir = Point(1f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.START, MarkerOrient.Auto)
        assertAngleCloseTo(0f, angle, "Auto START right (1,0) → 0°")
    }

    @Test
    fun `orientAngleDegrees Auto START outDir pointing down gives 90 degrees`() {
        val v = MarkerVertex(point = Point(0f, 0f), inDir = Point(0f, 0f), outDir = Point(0f, 1f))
        val angle = orientAngleDegrees(v, MarkerPlacement.START, MarkerOrient.Auto)
        assertAngleCloseTo(90f, angle, "Auto START down (0,1) → 90°")
    }

    @Test
    fun `orientAngleDegrees Auto START outDir pointing left gives 180 degrees`() {
        val v = MarkerVertex(point = Point(0f, 0f), inDir = Point(0f, 0f), outDir = Point(-1f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.START, MarkerOrient.Auto)
        assertAngleCloseTo(180f, angle, "Auto START left (-1,0) → 180°")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O9  Auto at END — uses inDir only
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees Auto END inDir pointing down gives 90 degrees`() {
        val v = MarkerVertex(point = Point(10f, 10f), inDir = Point(0f, 1f), outDir = Point(0f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.END, MarkerOrient.Auto)
        assertAngleCloseTo(90f, angle, "Auto END down (0,1) → 90°")
    }

    @Test
    fun `orientAngleDegrees Auto END inDir pointing right gives 0 degrees`() {
        val v = MarkerVertex(point = Point(10f, 0f), inDir = Point(1f, 0f), outDir = Point(0f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.END, MarkerOrient.Auto)
        assertAngleCloseTo(0f, angle, "Auto END right (1,0) → 0°")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O10  Auto at MID — uses bisector of normalized inDir and outDir
    //
    //      inDir=(1,0), outDir=(0,1): both are unit vectors; their sum is
    //      (1,1), which normalized gives dir(1/√2, 1/√2) → atan2 = 45°.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees Auto MID right-angle join gives 45 degree bisector`() {
        // inDir from the right (1,0), outDir downward (0,1): bisector is 45°.
        val v = MarkerVertex(point = Point(10f, 0f), inDir = Point(1f, 0f), outDir = Point(0f, 1f))
        val angle = orientAngleDegrees(v, MarkerPlacement.MID, MarkerOrient.Auto)
        assertAngleCloseTo(45f, angle, "Auto MID bisector of right + down → 45°")
    }

    @Test
    fun `orientAngleDegrees Auto MID collinear join gives straight-through angle`() {
        // Both tangents point right (1,0); bisector is also right → 0°.
        val v = MarkerVertex(point = Point(5f, 0f), inDir = Point(1f, 0f), outDir = Point(1f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.MID, MarkerOrient.Auto)
        assertAngleCloseTo(0f, angle, "Auto MID collinear join → 0°")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O11  AutoStartReverse
    //
    //      At START: angle = Auto angle + 180°.
    //        outDir=(1,0) → Auto gives 0° → AutoStartReverse gives 180°.
    //      At END: identical to Auto (no extra flip).
    //        inDir=(1,0) → Auto gives 0° → AutoStartReverse also gives 0°.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees AutoStartReverse at START adds 180 to Auto angle`() {
        val v = MarkerVertex(point = Point(0f, 0f), inDir = Point(0f, 0f), outDir = Point(1f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.START, MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(180f, angle, "AutoStartReverse START right (1,0) → 180°")
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse at END is identical to Auto`() {
        // AutoStartReverse does NOT flip at END; it is only applied at START.
        val v = MarkerVertex(point = Point(10f, 0f), inDir = Point(1f, 0f), outDir = Point(0f, 0f))
        val angle = orientAngleDegrees(v, MarkerPlacement.END, MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(0f, angle, "AutoStartReverse END right inDir (1,0) → 0° (same as Auto)")
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse at MID is identical to Auto`() {
        // AutoStartReverse does NOT flip at MID either.
        val v = MarkerVertex(point = Point(5f, 0f), inDir = Point(1f, 0f), outDir = Point(0f, 1f))
        val angle = orientAngleDegrees(v, MarkerPlacement.MID, MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(45f, angle, "AutoStartReverse MID right+down bisector → 45° (same as Auto)")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O12  Degenerate vertex — both in/out directions zero
    //
    //      The SVG spec lacuna: when the relevant direction vector(s) are zero
    //      (absent tangent), the angle collapses to 0° rather than NaN.
    //      Must also produce no NaN (finite result).
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees Auto degenerate vertex returns 0 degrees`() {
        // Both in/out zero: atan2(0,0) would be undefined; SVG says 0° in this case.
        val v = MarkerVertex(point = Point(5f, 5f), inDir = Point(0f, 0f), outDir = Point(0f, 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(v, placement, MarkerOrient.Auto)
            assertAngleCloseTo(0f, angle, "Auto degenerate at $placement → 0°")
        }
    }

    @Test
    fun `orientAngleDegrees Auto degenerate vertex is not NaN`() {
        val v = MarkerVertex(point = Point(5f, 5f), inDir = Point(0f, 0f), outDir = Point(0f, 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(v, placement, MarkerOrient.Auto)
            assertFalse(angle.isNaN(), "Auto degenerate at $placement must not return NaN")
        }
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse degenerate vertex is not NaN`() {
        val v = MarkerVertex(point = Point(5f, 5f), inDir = Point(0f, 0f), outDir = Point(0f, 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(v, placement, MarkerOrient.AutoStartReverse)
            assertFalse(angle.isNaN(), "AutoStartReverse degenerate at $placement must not return NaN")
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Private angle-comparison helpers (file-level, not local functions)
// ─────────────────────────────────────────────────────────────────────────────

/** Tolerance for angle comparisons in degrees. */
private const val ANGLE_EPSILON = 0.01f

/**
 * Normalizes an angle to the range [0°, 360°) via `((a % 360) + 360) % 360`.
 * This makes −180° equivalent to 180°, −90° equivalent to 270°, etc.
 */
private fun normalizeAngle(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

/**
 * Asserts that [actual] is within [ANGLE_EPSILON] of [expected] after both
 * have been normalized to [0°, 360°) — so the test is insensitive to
 * representation choices like −180° vs 180°.
 */
private fun assertAngleCloseTo(
    expected: Float,
    actual: Float,
    label: String,
) {
    val nExpected = normalizeAngle(expected)
    val nActual = normalizeAngle(actual)
    // Angular wrap-around: check within the period (handles 359° vs 0°).
    val diff = kotlin.math.min(kotlin.math.abs(nExpected - nActual), 360f - kotlin.math.abs(nExpected - nActual))
    assertCloseTo(0f, diff, epsilon = ANGLE_EPSILON, message = "$label expected ≈$nExpected° got ≈$nActual°")
}
