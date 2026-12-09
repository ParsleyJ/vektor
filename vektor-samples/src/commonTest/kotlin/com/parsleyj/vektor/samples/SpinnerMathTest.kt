package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f

/** Unit tests for the spinner demo's pulse radius and dash-crawl maths. */
class SpinnerMathTest {
    @Test
    fun spinner_dot_radius_stays_within_its_range_and_starts_at_minimum() {
        assertEquals(SPINNER_DOT_MIN_RADIUS, spinnerDotRadius(0f), TEST_DELTA)
        for (step in 0..20) {
            val radius = spinnerDotRadius(step * 0.1f)
            assertTrue(radius >= SPINNER_DOT_MIN_RADIUS - TEST_DELTA, "radius $radius below min")
            assertTrue(radius <= SPINNER_DOT_MAX_RADIUS + TEST_DELTA, "radius $radius above max")
        }
    }

    @Test
    fun spinner_dash_offset_covers_the_circumference_once_per_crawl_period() {
        val circumference = 100f
        assertEquals(0f, spinnerDashOffset(0f, circumference), TEST_DELTA)
        assertEquals(circumference / 2f, spinnerDashOffset(SPINNER_CRAWL_PERIOD_SECONDS / 2f, circumference), TEST_DELTA)
        assertEquals(0f, spinnerDashOffset(SPINNER_CRAWL_PERIOD_SECONDS, circumference), TEST_DELTA)
    }
}
