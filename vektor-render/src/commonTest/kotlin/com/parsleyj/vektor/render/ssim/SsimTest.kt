package com.parsleyj.vektor.render.ssim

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
        val luma = FloatArray(w * h) { (it % w).toFloat() / (w - 1) }
        val score = ssim(luma, luma.copyOf(), w, h)
        assertCloseTo(100f, score, epsilon = 0.001f)
    }

    @Test
    fun `identical uniform luma arrays score 100`() {
        val w = 16
        val h = 16
        val luma = FloatArray(w * h) { 0.5f }
        val score = ssim(luma, luma.copyOf(), w, h)
        assertCloseTo(100f, score, epsilon = 0.001f)
    }

    @Test
    fun `all-white versus all-black scores below 5`() {
        val w = 16
        val h = 16
        val white = FloatArray(w * h) { 1f }
        val black = FloatArray(w * h) { 0f }
        val score = ssim(white, black, w, h)
        assertTrue(score < 5f, "expected disjoint pattern SSIM < 5, got $score")
        assertTrue(score >= 0f, "SSIM must be clamped to >= 0, got $score")
    }

    @Test
    fun `symmetric in argument order`() {
        val w = 16
        val h = 16
        val a = FloatArray(w * h) { (it * 0.05f) % 1f }
        val b = FloatArray(w * h) { (it * 0.08f) % 1f }
        val ab = ssim(a, b, w, h)
        val ba = ssim(b, a, w, h)
        assertCloseTo(ab, ba, epsilon = 0.001f)
    }

    @Test
    fun `monotonic in alternating noise amplitude`() {
        val w = 16
        val h = 16
        val base = FloatArray(w * h) { (it % w).toFloat() / (w - 1) }

        val low = ssim(base, withNoise(base, 0.05f), w, h)
        val mid = ssim(base, withNoise(base, 0.20f), w, h)
        val high = ssim(base, withNoise(base, 0.40f), w, h)

        assertTrue(low > mid, "low-noise SSIM ($low) should exceed mid-noise SSIM ($mid)")
        assertTrue(mid > high, "mid-noise SSIM ($mid) should exceed high-noise SSIM ($high)")
    }

    @Test
    fun `mismatched array sizes raise`() {
        val w = 16
        val h = 16
        val ok = FloatArray(w * h)
        val short = FloatArray(w * h - 1)
        assertFailsWith<IllegalArgumentException> { ssim(ok, short, w, h) }
    }

    @Test
    fun `dimensions below window size raise`() {
        val w = 10
        val h = 10
        val luma = FloatArray(w * h) { 0.5f }
        assertFailsWith<IllegalArgumentException> { ssim(luma, luma.copyOf(), w, h) }
    }

    @Test
    fun `output is clamped to 0 to 100`() {
        val w = 16
        val h = 16
        val a =
            FloatArray(w * h) {
                if (it % 2 == 0) {
                    1f
                } else {
                    0f
                }
            }
        val b =
            FloatArray(w * h) {
                if (it % 2 == 0) {
                    0f
                } else {
                    1f
                }
            }
        val score = ssim(a, b, w, h)
        assertTrue(score in 0f..100f, "score $score must be in [0, 100]")
    }

    /** [base] perturbed by alternating-sign noise of amplitude [amp], clamped to 0..1. */
    private fun withNoise(
        base: FloatArray,
        amp: Float,
    ): FloatArray =
        FloatArray(base.size) { idx ->
            val sign =
                if (idx % 2 == 0) {
                    1f
                } else {
                    -1f
                }
            (base[idx] + amp * sign).coerceIn(0f, 1f)
        }
}

private fun assertCloseTo(
    expected: Float,
    actual: Float,
    epsilon: Float,
) {
    if (abs(expected - actual) > epsilon) {
        fail("expected $expected ± $epsilon, got $actual")
    }
}
