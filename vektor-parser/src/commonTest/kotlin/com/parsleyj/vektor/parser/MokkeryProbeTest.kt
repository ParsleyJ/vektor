package com.parsleyj.vektor.parser

import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.mock
import dev.mokkery.verify
import kotlin.test.Test
import kotlin.test.assertEquals

internal interface ProbeService {
    fun answer(question: String): Int
}

internal fun interface ProbeFn {
    fun apply(x: Int): Int
}

/**
 * ADR-0030 probe: Mokkery mocks a plain `internal interface` and an
 * `internal fun interface` on every target `commonTest` runs on.
 */
class MokkeryProbeTest {
    @Test
    fun `mocks an internal interface`() {
        val service = mock<ProbeService>()
        every { service.answer("life") } returns 42
        assertEquals(42, service.answer("life"))
        verify { service.answer("life") }
    }

    @Test
    fun `mocks an internal fun interface`() {
        val fn = mock<ProbeFn>()
        every { fn.apply(1) } returns 2
        assertEquals(2, fn.apply(1))
        verify { fn.apply(1) }
    }
}
