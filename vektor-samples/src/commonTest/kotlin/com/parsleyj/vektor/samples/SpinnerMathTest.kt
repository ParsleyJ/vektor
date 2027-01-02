package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f

/** Unit tests for the spinner demo's pulse radius and dash-crawl maths. */
class SpinnerMathTest {
    @Test
    fun spinner_dot_radius_stays_within_its_range_and_starts_at_minimum() {
        assertEquals(
            expected = SPINNER_DOT_MIN_RADIUS,
            actual = spinnerDotRadius(phase = 0f),
            absoluteTolerance = TEST_DELTA,
        )
        for (step in 0..20) {
            val radius = spinnerDotRadius(phase = step * 0.1f)
            assertTrue(actual = radius >= SPINNER_DOT_MIN_RADIUS - TEST_DELTA, message = "radius $radius below min")
            assertTrue(actual = radius <= SPINNER_DOT_MAX_RADIUS + TEST_DELTA, message = "radius $radius above max")
        }
    }

    @Test
    fun spinner_dash_offset_covers_the_circumference_once_per_crawl_period() {
        val circumference = 100f
        assertEquals(
            expected = 0f,
            actual = spinnerDashOffset(phase = 0f, circumference = circumference),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = circumference / 2f,
            actual = spinnerDashOffset(phase = SPINNER_CRAWL_PERIOD_SECONDS / 2f, circumference = circumference),
            absoluteTolerance = TEST_DELTA,
        )
        assertEquals(
            expected = 0f,
            actual = spinnerDashOffset(phase = SPINNER_CRAWL_PERIOD_SECONDS, circumference = circumference),
            absoluteTolerance = TEST_DELTA,
        )
    }
}
