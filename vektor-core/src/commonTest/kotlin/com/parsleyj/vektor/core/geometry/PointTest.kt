package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.geometry.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PointTest {
    @Test
    fun `construction roundtrips x and y`() {
        val p = Point(3f, 4f)
        assertEquals(3f, p.x)
        assertEquals(4f, p.y)
    }

    @Test
    fun `negative and zero values`() {
        val p = Point(-1.5f, 0f)
        assertEquals(-1.5f, p.x)
        assertEquals(0f, p.y)
    }

    @Test
    fun `equal points are equal`() {
        assertEquals(Point(1f, 2f), Point(1f, 2f))
    }

    @Test
    fun `different points are not equal`() {
        assertNotEquals(Point(1f, 2f), Point(2f, 1f))
    }

    @Test
    fun `NaN bit-pattern roundtrips`() {
        val p = Point(Float.NaN, Float.NaN)
        assertTrue(p.x.toRawBits() == Float.NaN.toRawBits())
        assertTrue(p.y.toRawBits() == Float.NaN.toRawBits())
        // Value-class equality is Long-bit equality, so two NaN Points are equal
        // even though Float.NaN != Float.NaN.
        assertEquals(Point(Float.NaN, Float.NaN), Point(Float.NaN, Float.NaN))
    }

    @Test
    fun `infinities roundtrip`() {
        val p = Point(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        assertEquals(Float.POSITIVE_INFINITY, p.x)
        assertEquals(Float.NEGATIVE_INFINITY, p.y)
    }
}
