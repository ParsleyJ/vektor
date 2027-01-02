package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SizeTest {
    @Test
    fun `construction and equality`() {
        assertEquals(expected = Size(width = 10f, height = 20f), actual = Size(width = 10f, height = 20f))
    }

    @Test
    fun `non-empty size is not empty`() {
        assertFalse(actual = Size(width = 10f, height = 20f).isEmpty)
    }

    @Test
    fun `zero-width size is empty`() {
        assertTrue(actual = Size(width = 0f, height = 10f).isEmpty)
    }

    @Test
    fun `zero-height size is empty`() {
        assertTrue(actual = Size(width = 10f, height = 0f).isEmpty)
    }

    @Test
    fun `negative-width size is empty`() {
        assertTrue(actual = Size(width = -1f, height = 10f).isEmpty)
    }

    @Test
    fun `negative-height size is empty`() {
        assertTrue(actual = Size(width = 10f, height = -1f).isEmpty)
    }

    @Test
    fun `NaN dimensions are not considered empty`() {
        // IEEE-754: any comparison with NaN is false, so `width <= 0f` is false for NaN.
        // Document the behavior: callers needing NaN-handling check explicitly.
        assertFalse(actual = Size(width = Float.NaN, height = 10f).isEmpty)
        assertFalse(actual = Size(width = 10f, height = Float.NaN).isEmpty)
    }
}
