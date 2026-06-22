package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PaintTest {
    @Test
    fun `Paint Solid carries its color`() {
        val paint = Paint.Solid(TestColors.RED)
        assertEquals(TestColors.RED, paint.color)
    }

    @Test
    fun `Paint Solid uses structural equality`() {
        val a = Paint.Solid(Color.Resolved(0.5f, 0.25f, 0f, 1f))
        val b = Paint.Solid(Color.Resolved(0.5f, 0.25f, 0f, 1f))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun `Paint Solid distinguishes alpha`() {
        val opaque = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f))
        val semi = Paint.Solid(Color.Resolved(0f, 0f, 0f, 0.5f))
        assertNotEquals(opaque, semi)
    }
}
