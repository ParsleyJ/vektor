package com.parsleyj.vektor.perf

import kotlin.test.Test
import kotlin.test.assertEquals

class StatsTest {
    @Test
    fun `fully separated samples give the smallest exact p`() {
        // C(6,3) = 20 splits; only one puts all three candidate values on top.
        assertEquals(1.0 / 20, rankSumPGreater(listOf(1.0, 2.0, 3.0), listOf(4.0, 5.0, 6.0)), 1e-12)
        assertEquals(1.0, rankSumPGreater(listOf(4.0, 5.0, 6.0), listOf(1.0, 2.0, 3.0)), 1e-12)
    }

    @Test
    fun `all ties give p of one`() {
        assertEquals(1.0, rankSumPGreater(listOf(7.0, 7.0), listOf(7.0, 7.0)), 1e-12)
    }

    @Test
    fun `partial ties use mid-ranks`() {
        // Pooled ranks 1, 2.5, 2.5, 4; candidate {2.5, 4} sums to 6.5, reached by 2 of 6 splits.
        assertEquals(2.0 / 6, rankSumPGreater(listOf(1.0, 2.0), listOf(2.0, 3.0)), 1e-12)
    }

    @Test
    fun `quartiles interpolate linearly`() {
        // Q1 = 2, Q3 = 4, median 3.
        assertEquals(2.0 / 3, relativeIqr(listOf(1.0, 2.0, 3.0, 4.0, 5.0)), 1e-12)
    }
}
