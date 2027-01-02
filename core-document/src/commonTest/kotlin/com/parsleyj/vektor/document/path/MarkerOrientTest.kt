package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * Tests for [orientAngleDegrees] covering the SVG §11.6.2 marker-orientation
 * algorithm.
 *
 * Angle-comparison convention:
 *   Angles are normalized to [0°, 360°) via [normalizeAngle] before
 *   comparison, so −180° and 180° are equivalent, and the tolerance
 *   [ANGLE_EPSILON] is 0.01°.
 *
 * Direction convention:
 *   [MarkerVertex.inDir] and [MarkerVertex.outDir] are raw (un-normalized)
 *   vectors; [orientAngleDegrees] normalizes them internally before
 *   applying atan2.
 */
class MarkerOrientTest {
    // ─────────────────────────────────────────────────────────────────────────
    // O7  Fixed angle wins regardless of vertex tangents and placement
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees fixed angle 30 at START returns 30`() {
        // Explicit angle always wins; the vertex tangents and placement are irrelevant.
        val v =
            MarkerVertex(point = Point(x = 0f, y = 0f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 1f, y = 0f))
        val angle =
            orientAngleDegrees(
                vertex = v,
                placement = MarkerPlacement.START,
                orient = MarkerOrient.Angle(degrees = 30f),
            )
        assertAngleCloseTo(expected = 30f, actual = angle, label = "fixed Angle(30) at START")
    }

    @Test
    fun `orientAngleDegrees fixed angle 0 at MID returns 0`() {
        val v =
            MarkerVertex(point = Point(x = 5f, y = 5f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 1f))
        val angle =
            orientAngleDegrees(vertex = v, placement = MarkerPlacement.MID, orient = MarkerOrient.Angle(degrees = 0f))
        assertAngleCloseTo(expected = 0f, actual = angle, label = "fixed Angle(0) at MID")
    }

    @Test
    fun `orientAngleDegrees fixed angle 270 at END returns 270`() {
        val v =
            MarkerVertex(point = Point(x = 10f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 0f))
        val angle =
            orientAngleDegrees(vertex = v, placement = MarkerPlacement.END, orient = MarkerOrient.Angle(degrees = 270f))
        assertAngleCloseTo(expected = 270f, actual = angle, label = "fixed Angle(270) at END")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O8  Auto at START — uses outDir only
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `orientAngleDegrees Auto START outDir pointing right gives 0 degrees`() {
        val v =
            MarkerVertex(point = Point(x = 0f, y = 0f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 1f, y = 0f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.START, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 0f, actual = angle, label = "Auto START right (1,0) → 0°")
    }

    /** @covers SVG11.11.6.4.04 */
    @Test
    fun `orientAngleDegrees Auto START outDir pointing down gives 90 degrees`() {
        val v =
            MarkerVertex(point = Point(x = 0f, y = 0f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 0f, y = 1f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.START, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 90f, actual = angle, label = "Auto START down (0,1) → 90°")
    }

    @Test
    fun `orientAngleDegrees Auto START outDir pointing left gives 180 degrees`() {
        val v =
            MarkerVertex(point = Point(x = 0f, y = 0f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = -1f, y = 0f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.START, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 180f, actual = angle, label = "Auto START left (-1,0) → 180°")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O9  Auto at END — uses inDir only
    // ─────────────────────────────────────────────────────────────────────────

    /** @covers SVG11.11.6.4.03 */
    @Test
    fun `orientAngleDegrees Auto END inDir pointing down gives 90 degrees`() {
        val v =
            MarkerVertex(point = Point(x = 10f, y = 10f), inDir = Point(x = 0f, y = 1f), outDir = Point(x = 0f, y = 0f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.END, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 90f, actual = angle, label = "Auto END down (0,1) → 90°")
    }

    @Test
    fun `orientAngleDegrees Auto END inDir pointing right gives 0 degrees`() {
        val v =
            MarkerVertex(point = Point(x = 10f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 0f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.END, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 0f, actual = angle, label = "Auto END right (1,0) → 0°")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // O10  Auto at MID — uses bisector of normalized inDir and outDir
    //
    //      inDir=(1,0), outDir=(0,1): both are unit vectors; their sum is
    //      (1,1), which normalized gives dir(1/√2, 1/√2) → atan2 = 45°.
    // ─────────────────────────────────────────────────────────────────────────

    /** @covers SVG11.11.6.4.02 */
    @Test
    fun `orientAngleDegrees Auto MID right-angle join gives 45 degree bisector`() {
        // inDir from the right (1,0), outDir downward (0,1): bisector is 45°.
        val v =
            MarkerVertex(point = Point(x = 10f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 1f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.MID, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 45f, actual = angle, label = "Auto MID bisector of right + down → 45°")
    }

    @Test
    fun `orientAngleDegrees Auto MID collinear join gives straight-through angle`() {
        // Both tangents point right (1,0); bisector is also right → 0°.
        val v =
            MarkerVertex(point = Point(x = 5f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 1f, y = 0f))
        val angle = orientAngleDegrees(vertex = v, placement = MarkerPlacement.MID, orient = MarkerOrient.Auto)
        assertAngleCloseTo(expected = 0f, actual = angle, label = "Auto MID collinear join → 0°")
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
        val v =
            MarkerVertex(point = Point(x = 0f, y = 0f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 1f, y = 0f))
        val angle =
            orientAngleDegrees(vertex = v, placement = MarkerPlacement.START, orient = MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(expected = 180f, actual = angle, label = "AutoStartReverse START right (1,0) → 180°")
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse at END is identical to Auto`() {
        // AutoStartReverse does NOT flip at END; it is only applied at START.
        val v =
            MarkerVertex(point = Point(x = 10f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 0f))
        val angle =
            orientAngleDegrees(vertex = v, placement = MarkerPlacement.END, orient = MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(
            expected = 0f,
            actual = angle,
            label = "AutoStartReverse END right inDir (1,0) → 0° (same as Auto)",
        )
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse at MID is identical to Auto`() {
        // AutoStartReverse does NOT flip at MID either.
        val v =
            MarkerVertex(point = Point(x = 5f, y = 0f), inDir = Point(x = 1f, y = 0f), outDir = Point(x = 0f, y = 1f))
        val angle =
            orientAngleDegrees(vertex = v, placement = MarkerPlacement.MID, orient = MarkerOrient.AutoStartReverse)
        assertAngleCloseTo(
            expected = 45f,
            actual = angle,
            label = "AutoStartReverse MID right+down bisector → 45° (same as Auto)",
        )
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
        val v =
            MarkerVertex(point = Point(x = 5f, y = 5f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 0f, y = 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(vertex = v, placement = placement, orient = MarkerOrient.Auto)
            assertAngleCloseTo(expected = 0f, actual = angle, label = "Auto degenerate at $placement → 0°")
        }
    }

    @Test
    fun `orientAngleDegrees Auto degenerate vertex is not NaN`() {
        val v =
            MarkerVertex(point = Point(x = 5f, y = 5f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 0f, y = 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(vertex = v, placement = placement, orient = MarkerOrient.Auto)
            assertFalse(actual = angle.isNaN(), message = "Auto degenerate at $placement must not return NaN")
        }
    }

    @Test
    fun `orientAngleDegrees AutoStartReverse degenerate vertex is not NaN`() {
        val v =
            MarkerVertex(point = Point(x = 5f, y = 5f), inDir = Point(x = 0f, y = 0f), outDir = Point(x = 0f, y = 0f))
        for (placement in MarkerPlacement.entries) {
            val angle = orientAngleDegrees(vertex = v, placement = placement, orient = MarkerOrient.AutoStartReverse)
            assertFalse(
                actual = angle.isNaN(),
                message = "AutoStartReverse degenerate at $placement must not return NaN",
            )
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
    val nExpected = normalizeAngle(degrees = expected)
    val nActual = normalizeAngle(degrees = actual)
    // Angular wrap-around: check within the period (handles 359° vs 0°).
    val diff =
        kotlin.math.min(
            a = kotlin.math.abs(x = nExpected - nActual),
            b =
                360f - kotlin.math.abs(x = nExpected - nActual),
        )
    assertCloseTo(
        expected = 0f,
        actual = diff,
        epsilon = ANGLE_EPSILON,
        message = "$label expected ≈$nExpected° got ≈$nActual°",
    )
}
