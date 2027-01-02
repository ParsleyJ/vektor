package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PointTest {
    @Test
    fun `construction roundtrips x and y`() {
        val p = Point(x = 3f, y = 4f)
        assertEquals(expected = 3f, actual = p.x)
        assertEquals(expected = 4f, actual = p.y)
    }

    @Test
    fun `negative and zero values`() {
        val p = Point(x = -1.5f, y = 0f)
        assertEquals(expected = -1.5f, actual = p.x)
        assertEquals(expected = 0f, actual = p.y)
    }

    @Test
    fun `equal points are equal`() {
        assertEquals(expected = Point(x = 1f, y = 2f), actual = Point(x = 1f, y = 2f))
    }

    @Test
    fun `different points are not equal`() {
        assertNotEquals(illegal = Point(x = 1f, y = 2f), actual = Point(x = 2f, y = 1f))
    }

    @Test
    fun `NaN bit-pattern roundtrips`() {
        val p = Point(x = Float.NaN, y = Float.NaN)
        assertTrue(actual = p.x.toRawBits() == Float.NaN.toRawBits())
        assertTrue(actual = p.y.toRawBits() == Float.NaN.toRawBits())
        // Value-class equality is Long-bit equality, so two NaN Points are equal
        // even though Float.NaN != Float.NaN.
        assertEquals(expected = Point(x = Float.NaN, y = Float.NaN), actual = Point(x = Float.NaN, y = Float.NaN))
    }

    @Test
    fun `infinities roundtrip`() {
        val p = Point(x = Float.POSITIVE_INFINITY, y = Float.NEGATIVE_INFINITY)
        assertEquals(expected = Float.POSITIVE_INFINITY, actual = p.x)
        assertEquals(expected = Float.NEGATIVE_INFINITY, actual = p.y)
    }
}
