package com.parsleyj.vektor.raster.ssim

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

class SsimTest {
    @Test
    fun `identical luma arrays score 100`() {
        val w = 16
        val h = 16
        val luma = FloatArray(size = w * h) { (it % w).toFloat() / (w - 1) }
        val score = ssim(lumaA = luma, lumaB = luma.copyOf(), width = w, height = h)
        assertCloseTo(expected = 100f, actual = score, epsilon = 0.001f)
    }

    @Test
    fun `identical uniform luma arrays score 100`() {
        val w = 16
        val h = 16
        val luma = FloatArray(size = w * h) { 0.5f }
        val score = ssim(lumaA = luma, lumaB = luma.copyOf(), width = w, height = h)
        assertCloseTo(expected = 100f, actual = score, epsilon = 0.001f)
    }

    @Test
    fun `all-white versus all-black scores below 5`() {
        val w = 16
        val h = 16
        val white = FloatArray(size = w * h) { 1f }
        val black = FloatArray(size = w * h) { 0f }
        val score = ssim(lumaA = white, lumaB = black, width = w, height = h)
        assertTrue(actual = score < 5f, message = "expected disjoint pattern SSIM < 5, got $score")
        assertTrue(actual = score >= 0f, message = "SSIM must be clamped to >= 0, got $score")
    }

    @Test
    fun `symmetric in argument order`() {
        val w = 16
        val h = 16
        val a = FloatArray(size = w * h) { (it * 0.05f) % 1f }
        val b = FloatArray(size = w * h) { (it * 0.08f) % 1f }
        val ab = ssim(lumaA = a, lumaB = b, width = w, height = h)
        val ba = ssim(lumaA = b, lumaB = a, width = w, height = h)
        assertCloseTo(expected = ab, actual = ba, epsilon = 0.001f)
    }

    @Test
    fun `monotonic in alternating noise amplitude`() {
        val w = 16
        val h = 16
        val base = FloatArray(size = w * h) { (it % w).toFloat() / (w - 1) }

        val low = ssim(lumaA = base, lumaB = withNoise(base = base, amp = 0.05f), width = w, height = h)
        val mid = ssim(lumaA = base, lumaB = withNoise(base = base, amp = 0.20f), width = w, height = h)
        val high = ssim(lumaA = base, lumaB = withNoise(base = base, amp = 0.40f), width = w, height = h)

        assertTrue(actual = low > mid, message = "low-noise SSIM ($low) should exceed mid-noise SSIM ($mid)")
        assertTrue(actual = mid > high, message = "mid-noise SSIM ($mid) should exceed high-noise SSIM ($high)")
    }

    @Test
    fun `mismatched array sizes raise`() {
        val w = 16
        val h = 16
        val ok = FloatArray(size = w * h)
        val short = FloatArray(size = w * h - 1)
        assertFailsWith<IllegalArgumentException> { ssim(lumaA = ok, lumaB = short, width = w, height = h) }
    }

    @Test
    fun `dimensions below window size raise`() {
        val w = 10
        val h = 10
        val luma = FloatArray(size = w * h) { 0.5f }
        assertFailsWith<IllegalArgumentException> { ssim(lumaA = luma, lumaB = luma.copyOf(), width = w, height = h) }
    }

    @Test
    fun `output is clamped to 0 to 100`() {
        val w = 16
        val h = 16
        val a =
            FloatArray(size = w * h) {
                if (it % 2 == 0) {
                    1f
                } else {
                    0f
                }
            }
        val b =
            FloatArray(size = w * h) {
                if (it % 2 == 0) {
                    0f
                } else {
                    1f
                }
            }
        val score = ssim(lumaA = a, lumaB = b, width = w, height = h)
        assertTrue(actual = score in 0f..100f, message = "score $score must be in [0, 100]")
    }

    /** [base] perturbed by alternating-sign noise of amplitude [amp], clamped to 0..1. */
    private fun withNoise(
        base: FloatArray,
        amp: Float,
    ): FloatArray =
        FloatArray(size = base.size) { idx ->
            val sign =
                if (idx % 2 == 0) {
                    1f
                } else {
                    -1f
                }
            (base[idx] + amp * sign).coerceIn(minimumValue = 0f, maximumValue = 1f)
        }
}

private fun assertCloseTo(
    expected: Float,
    actual: Float,
    epsilon: Float,
) {
    if (abs(x = expected - actual) > epsilon) {
        fail(message = "expected $expected ± $epsilon, got $actual")
    }
}
