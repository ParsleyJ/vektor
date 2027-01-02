package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.paint.Color
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TEST_DELTA = 0.001f
private const val TEST_PERIOD = 2f
private const val TEST_HALF_TURN = 3.1415927f
private const val TEST_CIRCLE_RADIUS = 10f
private const val TEST_CENTRE_X = 50f
private const val TEST_CENTRE_Y = 60f
private const val TEST_MAX_DELTA = 0.1f

/**
 * Unit tests for the shared animation maths: frame-delta clamping, phase
 * advance, periodic wrapping, easing, orbit geometry and colour lerp.
 */
class AnimationMathTest {
    @Test
    fun clamp_keeps_normal_deltas_and_caps_stalled_frames() {
        assertEquals(expected = 0.016f, actual = clampFrameDelta(seconds = 0.016f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = TEST_MAX_DELTA, actual = clampFrameDelta(seconds = 5f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 0f, actual = clampFrameDelta(seconds = -1f), absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun advance_phase_scales_delta_by_speed() {
        assertEquals(
            expected = 1.5f,
            actual = advancePhase(phase = 1f, deltaSeconds = 0.25f, speed = 2f),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 1f,
            actual = advancePhase(phase = 1f, deltaSeconds = 0f, speed = 4f),
            absoluteTolerance = TEST_DELTA,
        )
    }

    @Test
    fun periodic_progress_wraps_including_negative_phases() {
        assertEquals(
            expected = 0f,
            actual = periodicProgress(phase = 0f, period = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 0.5f,
            actual = periodicProgress(phase = 1f, period = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 0f,
            actual = periodicProgress(phase = TEST_PERIOD, period = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 0.5f,
            actual = periodicProgress(phase = -1f, period = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
    }

    @Test
    fun triangle_wave_rises_then_falls() {
        assertEquals(expected = 0f, actual = triangleWave(progress = 0f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 1f, actual = triangleWave(progress = 0.5f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 0f, actual = triangleWave(progress = 1f), absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun ease_in_out_sine_hits_endpoints_and_midpoint() {
        assertEquals(expected = 0f, actual = easeInOutSine(progress = 0f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 0.5f, actual = easeInOutSine(progress = 0.5f), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 1f, actual = easeInOutSine(progress = 1f), absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun orbit_point_at_zero_angle_is_on_positive_x_axis() {
        val point =
            orbitPoint(centre = Point(x = TEST_CENTRE_X, y = TEST_CENTRE_Y), radius = TEST_CIRCLE_RADIUS, angle = 0f)
        assertEquals(expected = TEST_CENTRE_X + TEST_CIRCLE_RADIUS, actual = point.x, absoluteTolerance = TEST_DELTA)
        assertEquals(expected = TEST_CENTRE_Y, actual = point.y, absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun orbit_point_at_quarter_turn_is_below_centre() {
        val point =
            orbitPoint(
                centre = Point(x = TEST_CENTRE_X, y = TEST_CENTRE_Y),
                radius = TEST_CIRCLE_RADIUS,
                angle =
                    TEST_HALF_TURN / 2f,
            )
        assertEquals(expected = TEST_CENTRE_X, actual = point.x, absoluteTolerance = TEST_DELTA)
        assertEquals(expected = TEST_CENTRE_Y + TEST_CIRCLE_RADIUS, actual = point.y, absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun orbit_angle_completes_one_turn_per_period() {
        assertEquals(
            expected = 0f,
            actual = orbitAngleRadians(phase = 0f, periodSeconds = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 0f,
            actual = orbitAngleRadians(phase = TEST_PERIOD, periodSeconds = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = TEST_HALF_TURN,
            actual = orbitAngleRadians(phase = TEST_PERIOD / 2f, periodSeconds = TEST_PERIOD),
            absoluteTolerance = TEST_DELTA,
        )
    }

    @Test
    fun lerp_color_returns_endpoints_at_zero_and_one() {
        val from = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)
        val to = Color.Resolved(r = 1f, g = 0.5f, b = 0f, a = 1f)
        assertEquals(expected = from, actual = lerpColor(from = from, to = to, progress = 0f))
        assertEquals(expected = to, actual = lerpColor(from = from, to = to, progress = 1f))
    }
}
