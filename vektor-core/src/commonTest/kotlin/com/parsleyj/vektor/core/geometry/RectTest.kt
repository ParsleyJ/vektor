package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RectTest {
    @Test
    fun `computed right and bottom`() {
        val r = Rect(10f, 20f, 30f, 40f)
        assertEquals(40f, r.right)
        assertEquals(60f, r.bottom)
    }

    @Test
    fun `positive rect is not empty`() {
        assertFalse(Rect(0f, 0f, 10f, 10f).isEmpty)
    }

    @Test
    fun `zero-width rect is empty`() {
        assertTrue(Rect(0f, 0f, 0f, 10f).isEmpty)
    }

    @Test
    fun `zero-height rect is empty`() {
        assertTrue(Rect(0f, 0f, 10f, 0f).isEmpty)
    }

    @Test
    fun `negative-width rect is empty`() {
        assertTrue(Rect(0f, 0f, -1f, 10f).isEmpty)
    }

    @Test
    fun `union - overlapping rects`() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(5f, 5f, 10f, 10f)
        assertEquals(Rect(0f, 0f, 15f, 15f), a.union(b))
    }

    @Test
    fun `union - disjoint rects returns bounding box`() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(20f, 20f, 5f, 5f)
        assertEquals(Rect(0f, 0f, 25f, 25f), a.union(b))
    }

    @Test
    fun `union - with empty returns non-empty`() {
        val a = Rect(0f, 0f, 10f, 10f)
        val empty = Rect(0f, 0f, 0f, 0f)
        assertEquals(a, a.union(empty))
        assertEquals(a, empty.union(a))
    }

    @Test
    fun `union - of two empties is empty`() {
        val empty = Rect(0f, 0f, 0f, 0f)
        assertTrue(empty.union(empty).isEmpty)
    }

    @Test
    fun `intersect - overlapping rects`() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(5f, 5f, 10f, 10f)
        assertEquals(Rect(5f, 5f, 5f, 5f), a.intersect(b))
    }

    @Test
    fun `intersect - disjoint rects returns null`() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(20f, 20f, 5f, 5f)
        assertNull(a.intersect(b))
    }

    @Test
    fun `intersect - contained rect returns contained`() {
        val outer = Rect(0f, 0f, 100f, 100f)
        val inner = Rect(10f, 10f, 20f, 20f)
        assertEquals(inner, outer.intersect(inner))
    }

    @Test
    fun `intersect - edge-touching is disjoint`() {
        // Rects touching at right edge: a.right == b.x → zero-width overlap → null.
        val a = Rect(10f, 0f, 10f, 10f)
        val b = Rect(20f, 0f, 10f, 10f)
        assertNull(a.intersect(b))
    }

    @Test
    fun `contains - inside point`() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertTrue(r.contains(Point(5f, 5f)))
    }

    @Test
    fun `contains - origin corner`() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertTrue(r.contains(Point(0f, 0f)))
    }

    @Test
    fun `contains - excludes right edge`() {
        // Half-open convention: [x, x+width) × [y, y+height).
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(10f, 5f)))
    }

    @Test
    fun `contains - excludes bottom edge`() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(5f, 10f)))
    }

    @Test
    fun `contains - excludes outside point`() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(15f, 5f)))
    }
}
