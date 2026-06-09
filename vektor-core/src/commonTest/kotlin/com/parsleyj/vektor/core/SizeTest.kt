package com.parsleyj.vektor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SizeTest {
    @Test
    fun construction_and_equality() {
        assertEquals(Size(10f, 20f), Size(10f, 20f))
    }

    @Test
    fun nonempty_size_is_not_empty() {
        assertFalse(Size(10f, 20f).isEmpty)
    }

    @Test
    fun zero_width_is_empty() {
        assertTrue(Size(0f, 10f).isEmpty)
    }

    @Test
    fun zero_height_is_empty() {
        assertTrue(Size(10f, 0f).isEmpty)
    }

    @Test
    fun negative_width_is_empty() {
        assertTrue(Size(-1f, 10f).isEmpty)
    }

    @Test
    fun negative_height_is_empty() {
        assertTrue(Size(10f, -1f).isEmpty)
    }

    @Test
    fun nan_dimensions_are_not_considered_empty() {
        // IEEE-754: any comparison with NaN is false, so `width <= 0f` is false for NaN.
        // Document the behavior: callers needing NaN-handling check explicitly.
        assertFalse(Size(Float.NaN, 10f).isEmpty)
        assertFalse(Size(10f, Float.NaN).isEmpty)
    }
}
