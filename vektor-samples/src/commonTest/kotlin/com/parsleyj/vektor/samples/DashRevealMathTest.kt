package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Unit tests for [dashOffsetFor] — the pure math helper that converts a
 * [0, 1] animation progress fraction into a `strokeDashOffset` value for
 * the dash-reveal animation.
 *
 * `progress = 0` → fully un-drawn (offset == pathLength).
 * `progress = 1` → fully drawn (offset == 0).
 * Values outside [0, 1] are clamped.
 */
class DashRevealMathTest {
    @Test
    fun progress_zero_returns_full_path_length() {
        val pathLength = 300f
        assertEquals(pathLength, dashOffsetFor(pathLength, 0f), 0.001f)
    }

    @Test
    fun progress_one_returns_zero() {
        val pathLength = 300f
        assertEquals(0f, dashOffsetFor(pathLength, 1f), 0.001f)
    }

    @Test
    fun progress_half_returns_half_path_length() {
        val pathLength = 200f
        assertEquals(pathLength / 2f, dashOffsetFor(pathLength, 0.5f), 0.001f)
    }

    @Test
    fun progress_below_zero_is_clamped_to_zero() {
        val pathLength = 150f
        // progress=-1 should clamp to 0 → offset == pathLength
        assertEquals(pathLength, dashOffsetFor(pathLength, -1f), 0.001f)
    }

    @Test
    fun progress_above_one_is_clamped_to_one() {
        val pathLength = 150f
        // progress=2 should clamp to 1 → offset == 0
        assertEquals(0f, dashOffsetFor(pathLength, 2f), 0.001f)
    }
}
