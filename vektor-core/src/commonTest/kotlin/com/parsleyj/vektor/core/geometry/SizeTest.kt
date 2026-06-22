package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SizeTest {
    @Test
    fun `construction and equality`() {
        assertEquals(Size(10f, 20f), Size(10f, 20f))
    }

    @Test
    fun `non-empty size is not empty`() {
        assertFalse(Size(10f, 20f).isEmpty)
    }

    @Test
    fun `zero-width size is empty`() {
        assertTrue(Size(0f, 10f).isEmpty)
    }

    @Test
    fun `zero-height size is empty`() {
        assertTrue(Size(10f, 0f).isEmpty)
    }

    @Test
    fun `negative-width size is empty`() {
        assertTrue(Size(-1f, 10f).isEmpty)
    }

    @Test
    fun `negative-height size is empty`() {
        assertTrue(Size(10f, -1f).isEmpty)
    }

    @Test
    fun `NaN dimensions are not considered empty`() {
        // IEEE-754: any comparison with NaN is false, so `width <= 0f` is false for NaN.
        // Document the behavior: callers needing NaN-handling check explicitly.
        assertFalse(Size(Float.NaN, 10f).isEmpty)
        assertFalse(Size(10f, Float.NaN).isEmpty)
    }
}
