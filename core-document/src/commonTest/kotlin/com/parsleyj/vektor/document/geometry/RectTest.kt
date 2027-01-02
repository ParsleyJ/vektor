package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RectTest {
    @Test
    fun `computed right and bottom`() {
        val r = Rect(x = 10f, y = 20f, width = 30f, height = 40f)
        assertEquals(expected = 40f, actual = r.right)
        assertEquals(expected = 60f, actual = r.bottom)
    }

    @Test
    fun `positive rect is not empty`() {
        assertFalse(actual = Rect(x = 0f, y = 0f, width = 10f, height = 10f).isEmpty)
    }

    @Test
    fun `zero-width rect is empty`() {
        assertTrue(actual = Rect(x = 0f, y = 0f, width = 0f, height = 10f).isEmpty)
    }

    @Test
    fun `zero-height rect is empty`() {
        assertTrue(actual = Rect(x = 0f, y = 0f, width = 10f, height = 0f).isEmpty)
    }

    @Test
    fun `negative-width rect is empty`() {
        assertTrue(actual = Rect(x = 0f, y = 0f, width = -1f, height = 10f).isEmpty)
    }

    @Test
    fun `union - overlapping rects`() {
        val a = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val b = Rect(x = 5f, y = 5f, width = 10f, height = 10f)
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 15f, height = 15f), actual = a.union(other = b))
    }

    @Test
    fun `union - disjoint rects returns bounding box`() {
        val a = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val b = Rect(x = 20f, y = 20f, width = 5f, height = 5f)
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 25f, height = 25f), actual = a.union(other = b))
    }

    @Test
    fun `union - with empty returns non-empty`() {
        val a = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val empty = Rect(x = 0f, y = 0f, width = 0f, height = 0f)
        assertEquals(expected = a, actual = a.union(other = empty))
        assertEquals(expected = a, actual = empty.union(other = a))
    }

    @Test
    fun `union - of two empties is empty`() {
        val empty = Rect(x = 0f, y = 0f, width = 0f, height = 0f)
        assertTrue(actual = empty.union(other = empty).isEmpty)
    }

    @Test
    fun `intersect - overlapping rects`() {
        val a = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val b = Rect(x = 5f, y = 5f, width = 10f, height = 10f)
        assertEquals(expected = Rect(x = 5f, y = 5f, width = 5f, height = 5f), actual = a.intersect(other = b))
    }

    @Test
    fun `intersect - disjoint rects returns null`() {
        val a = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val b = Rect(x = 20f, y = 20f, width = 5f, height = 5f)
        assertNull(actual = a.intersect(other = b))
    }

    @Test
    fun `intersect - contained rect returns contained`() {
        val outer = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
        val inner = Rect(x = 10f, y = 10f, width = 20f, height = 20f)
        assertEquals(expected = inner, actual = outer.intersect(other = inner))
    }

    @Test
    fun `intersect - edge-touching is disjoint`() {
        // Rects touching at right edge: a.right == b.x → zero-width overlap → null.
        val a = Rect(x = 10f, y = 0f, width = 10f, height = 10f)
        val b = Rect(x = 20f, y = 0f, width = 10f, height = 10f)
        assertNull(actual = a.intersect(other = b))
    }

    @Test
    fun `contains - inside point`() {
        val r = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        assertTrue(actual = r.contains(p = Point(x = 5f, y = 5f)))
    }

    @Test
    fun `contains - origin corner`() {
        val r = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        assertTrue(actual = r.contains(p = Point(x = 0f, y = 0f)))
    }

    @Test
    fun `contains - excludes right edge`() {
        // Half-open convention: [x, x+width) × [y, y+height).
        val r = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        assertFalse(actual = r.contains(p = Point(x = 10f, y = 5f)))
    }

    @Test
    fun `contains - excludes bottom edge`() {
        val r = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        assertFalse(actual = r.contains(p = Point(x = 5f, y = 10f)))
    }

    @Test
    fun `contains - excludes outside point`() {
        val r = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        assertFalse(actual = r.contains(p = Point(x = 15f, y = 5f)))
    }
}
