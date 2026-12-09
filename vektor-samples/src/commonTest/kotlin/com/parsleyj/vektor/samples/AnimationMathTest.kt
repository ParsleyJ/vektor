package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.paint.Color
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
        assertEquals(0.016f, clampFrameDelta(0.016f), TEST_DELTA)
        assertEquals(TEST_MAX_DELTA, clampFrameDelta(5f), TEST_DELTA)
        assertEquals(0f, clampFrameDelta(-1f), TEST_DELTA)
    }

    @Test
    fun advance_phase_scales_delta_by_speed() {
        assertEquals(1.5f, advancePhase(1f, 0.25f, 2f), TEST_DELTA)
        assertEquals(1f, advancePhase(1f, 0f, 4f), TEST_DELTA)
    }

    @Test
    fun periodic_progress_wraps_including_negative_phases() {
        assertEquals(0f, periodicProgress(0f, TEST_PERIOD), TEST_DELTA)
        assertEquals(0.5f, periodicProgress(1f, TEST_PERIOD), TEST_DELTA)
        assertEquals(0f, periodicProgress(TEST_PERIOD, TEST_PERIOD), TEST_DELTA)
        assertEquals(0.5f, periodicProgress(-1f, TEST_PERIOD), TEST_DELTA)
    }

    @Test
    fun triangle_wave_rises_then_falls() {
        assertEquals(0f, triangleWave(0f), TEST_DELTA)
        assertEquals(1f, triangleWave(0.5f), TEST_DELTA)
        assertEquals(0f, triangleWave(1f), TEST_DELTA)
    }

    @Test
    fun ease_in_out_sine_hits_endpoints_and_midpoint() {
        assertEquals(0f, easeInOutSine(0f), TEST_DELTA)
        assertEquals(0.5f, easeInOutSine(0.5f), TEST_DELTA)
        assertEquals(1f, easeInOutSine(1f), TEST_DELTA)
    }

    @Test
    fun orbit_point_at_zero_angle_is_on_positive_x_axis() {
        val point = orbitPoint(Point(TEST_CENTRE_X, TEST_CENTRE_Y), TEST_CIRCLE_RADIUS, 0f)
        assertEquals(TEST_CENTRE_X + TEST_CIRCLE_RADIUS, point.x, TEST_DELTA)
        assertEquals(TEST_CENTRE_Y, point.y, TEST_DELTA)
    }

    @Test
    fun orbit_point_at_quarter_turn_is_below_centre() {
        val point = orbitPoint(Point(TEST_CENTRE_X, TEST_CENTRE_Y), TEST_CIRCLE_RADIUS, TEST_HALF_TURN / 2f)
        assertEquals(TEST_CENTRE_X, point.x, TEST_DELTA)
        assertEquals(TEST_CENTRE_Y + TEST_CIRCLE_RADIUS, point.y, TEST_DELTA)
    }

    @Test
    fun orbit_angle_completes_one_turn_per_period() {
        assertEquals(0f, orbitAngleRadians(0f, TEST_PERIOD), TEST_DELTA)
        assertEquals(0f, orbitAngleRadians(TEST_PERIOD, TEST_PERIOD), TEST_DELTA)
        assertEquals(TEST_HALF_TURN, orbitAngleRadians(TEST_PERIOD / 2f, TEST_PERIOD), TEST_DELTA)
    }

    @Test
    fun lerp_color_returns_endpoints_at_zero_and_one() {
        val from = Color.Resolved(0f, 0f, 0f, 1f)
        val to = Color.Resolved(1f, 0.5f, 0f, 1f)
        assertEquals(from, lerpColor(from, to, 0f))
        assertEquals(to, lerpColor(from, to, 1f))
    }
}
