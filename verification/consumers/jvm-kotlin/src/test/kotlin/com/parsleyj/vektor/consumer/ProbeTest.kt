package com.parsleyj.vektor.consumer

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

internal class ProbeTest {
    @Test
    fun `summary matches the recorded output`() =
        runBlocking {
            val expected = javaClass.getResource("/expected-summary.txt").let(::assertNotNull).readText()
            assertEquals(expected, probeSummary())
        }

    @Test
    fun `summary is stable across runs in one process`() =
        runBlocking {
            assertEquals(probeSummary(), probeSummary())
        }
}
