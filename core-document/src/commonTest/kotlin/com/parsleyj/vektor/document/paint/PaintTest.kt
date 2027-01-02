package com.parsleyj.vektor.document.paint

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PaintTest {
    @Test
    fun `Paint Solid carries its color`() {
        val paint = Paint.Solid(color = TestColors.RED)
        assertEquals(expected = TestColors.RED, actual = paint.color)
    }

    @Test
    fun `Paint Solid uses structural equality`() {
        val a = Paint.Solid(color = Color.Resolved(r = 0.5f, g = 0.25f, b = 0f, a = 1f))
        val b = Paint.Solid(color = Color.Resolved(r = 0.5f, g = 0.25f, b = 0f, a = 1f))
        assertEquals(expected = a, actual = b)
        assertEquals(expected = a.hashCode(), actual = b.hashCode())
    }

    @Test
    fun `Paint Solid distinguishes alpha`() {
        val opaque = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))
        val semi = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0.5f))
        assertNotEquals(illegal = opaque, actual = semi)
    }
}
