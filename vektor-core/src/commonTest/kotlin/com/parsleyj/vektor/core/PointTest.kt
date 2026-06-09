package com.parsleyj.vektor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PointTest {
    @Test
    fun construction_roundtrips_x_and_y() {
        val p = Point(3f, 4f)
        assertEquals(3f, p.x)
        assertEquals(4f, p.y)
    }

    @Test
    fun negative_and_zero_values() {
        val p = Point(-1.5f, 0f)
        assertEquals(-1.5f, p.x)
        assertEquals(0f, p.y)
    }

    @Test
    fun equal_points_are_equal() {
        assertEquals(Point(1f, 2f), Point(1f, 2f))
    }

    @Test
    fun different_points_are_not_equal() {
        assertNotEquals(Point(1f, 2f), Point(2f, 1f))
    }

    @Test
    fun nan_bit_pattern_roundtrips() {
        val p = Point(Float.NaN, Float.NaN)
        assertTrue(p.x.toRawBits() == Float.NaN.toRawBits())
        assertTrue(p.y.toRawBits() == Float.NaN.toRawBits())
        // Value-class equality is Long-bit equality, so two NaN Points are equal
        // even though Float.NaN != Float.NaN.
        assertEquals(Point(Float.NaN, Float.NaN), Point(Float.NaN, Float.NaN))
    }

    @Test
    fun infinities_roundtrip() {
        val p = Point(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        assertEquals(Float.POSITIVE_INFINITY, p.x)
        assertEquals(Float.NEGATIVE_INFINITY, p.y)
    }
}
