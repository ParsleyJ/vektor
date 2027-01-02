package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f

/** Unit tests for the animated drop shadow's bob height and height-to-shadow mapping. */
class AnimatedFilterMathTest {
    @Test
    fun bob_height_is_zero_at_rest_and_bounded_by_amplitude() {
        assertEquals(expected = 0f, actual = bobHeight(phase = 0f), absoluteTolerance = TEST_DELTA)
        for (step in 0..40) {
            val height = bobHeight(phase = step * 0.1f)
            assertTrue(
                actual = height >= -TEST_DELTA && height <= BOB_AMPLITUDE + TEST_DELTA,
                message = "height $height",
            )
        }
    }

    @Test
    fun shadow_grows_with_height() {
        val low = shadowForHeight(height = 0f)
        val high = shadowForHeight(height = BOB_AMPLITUDE)
        assertTrue(actual = high.offsetY > low.offsetY, message = "offset must rise with height")
        assertTrue(actual = high.blur > low.blur, message = "blur must rise with height")
    }
}
