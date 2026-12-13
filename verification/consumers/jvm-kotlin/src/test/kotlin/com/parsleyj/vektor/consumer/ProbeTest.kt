package com.parsleyj.vektor.consumer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

internal class ProbeTest {
    @Test
    fun `summary matches the recorded output`() {
        val expected = javaClass.getResource("/expected-summary.txt").let(::assertNotNull).readText()
        assertEquals(expected, probeSummary())
    }

    @Test
    fun `summary is stable across runs in one process`() {
        assertEquals(probeSummary(), probeSummary())
    }
}
