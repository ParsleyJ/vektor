package com.parsleyj.vektor.render.perf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Contracts for the benchmark summary statistics ([median], [percentile]) used by
 * the perf probe. Pure functions over a sample list — the only part of the
 * benchmark worth unit-testing; the timing harness itself is a measurement tool.
 */
class BenchStatsTest {
    @Test
    fun `median of an odd-length sample is the middle element`() {
        assertEquals(2.0, median(listOf(3.0, 1.0, 2.0)), 1e-9)
    }

    @Test
    fun `median of an even-length sample averages the two middle elements`() {
        assertEquals(2.5, median(listOf(4.0, 1.0, 3.0, 2.0)), 1e-9)
    }

    @Test
    fun `median of a single sample is that sample`() {
        assertEquals(5.0, median(listOf(5.0)), 1e-9)
    }

    @Test
    fun `percentile p50 matches the median by linear interpolation`() {
        // sorted 1..10, rank = 0.5 * 9 = 4.5 -> halfway between 5 and 6.
        assertEquals(5.5, percentile((1..10).map { it.toDouble() }, 50.0), 1e-9)
    }

    @Test
    fun `percentile p95 interpolates near the top of the range`() {
        // sorted 1..100, rank = 0.95 * 99 = 94.05 -> 95 + 0.05*(96-95) = 95.05.
        assertEquals(95.05, percentile((1..100).map { it.toDouble() }, 95.0), 1e-9)
    }

    @Test
    fun `percentile p0 and p100 are the min and max`() {
        val xs = listOf(7.0, 2.0, 9.0, 4.0)
        assertEquals(2.0, percentile(xs, 0.0), 1e-9)
        assertEquals(9.0, percentile(xs, 100.0), 1e-9)
    }

    @Test
    fun `percentile of a single sample is that sample`() {
        assertEquals(3.0, percentile(listOf(3.0), 95.0), 1e-9)
    }

    @Test
    fun `empty samples are rejected`() {
        assertFailsWith<IllegalArgumentException> { median(emptyList()) }
        assertFailsWith<IllegalArgumentException> { percentile(emptyList(), 95.0) }
    }

    @Test
    fun `out-of-range percentiles are rejected`() {
        assertFailsWith<IllegalArgumentException> { percentile(listOf(1.0), -1.0) }
        assertFailsWith<IllegalArgumentException> { percentile(listOf(1.0), 101.0) }
    }
}
