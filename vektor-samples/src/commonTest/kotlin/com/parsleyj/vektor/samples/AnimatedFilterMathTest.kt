package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f

/** Unit tests for the animated drop shadow's bob height and height-to-shadow mapping. */
class AnimatedFilterMathTest {
    @Test
    fun bob_height_is_zero_at_rest_and_bounded_by_amplitude() {
        assertEquals(0f, bobHeight(0f), TEST_DELTA)
        for (step in 0..40) {
            val height = bobHeight(step * 0.1f)
            assertTrue(height >= -TEST_DELTA && height <= BOB_AMPLITUDE + TEST_DELTA, "height $height")
        }
    }

    @Test
    fun shadow_grows_with_height() {
        val low = shadowForHeight(0f)
        val high = shadowForHeight(BOB_AMPLITUDE)
        assertTrue(high.offsetY > low.offsetY, "offset must rise with height")
        assertTrue(high.blur > low.blur, "blur must rise with height")
    }
}
