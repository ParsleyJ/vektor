package com.parsleyj.vektor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RectTest {
    @Test
    fun computed_right_and_bottom() {
        val r = Rect(10f, 20f, 30f, 40f)
        assertEquals(40f, r.right)
        assertEquals(60f, r.bottom)
    }

    @Test
    fun positive_rect_is_not_empty() {
        assertFalse(Rect(0f, 0f, 10f, 10f).isEmpty)
    }

    @Test
    fun zero_width_is_empty() {
        assertTrue(Rect(0f, 0f, 0f, 10f).isEmpty)
    }

    @Test
    fun zero_height_is_empty() {
        assertTrue(Rect(0f, 0f, 10f, 0f).isEmpty)
    }

    @Test
    fun negative_width_is_empty() {
        assertTrue(Rect(0f, 0f, -1f, 10f).isEmpty)
    }

    @Test
    fun union_overlapping_rects() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(5f, 5f, 10f, 10f)
        assertEquals(Rect(0f, 0f, 15f, 15f), a.union(b))
    }

    @Test
    fun union_disjoint_rects_returns_bounding_box() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(20f, 20f, 5f, 5f)
        assertEquals(Rect(0f, 0f, 25f, 25f), a.union(b))
    }

    @Test
    fun union_with_empty_returns_nonempty() {
        val a = Rect(0f, 0f, 10f, 10f)
        val empty = Rect(0f, 0f, 0f, 0f)
        assertEquals(a, a.union(empty))
        assertEquals(a, empty.union(a))
    }

    @Test
    fun union_of_two_empties_is_empty() {
        val empty = Rect(0f, 0f, 0f, 0f)
        assertTrue(empty.union(empty).isEmpty)
    }

    @Test
    fun intersect_overlapping_rects() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(5f, 5f, 10f, 10f)
        assertEquals(Rect(5f, 5f, 5f, 5f), a.intersect(b))
    }

    @Test
    fun intersect_disjoint_rects_returns_null() {
        val a = Rect(0f, 0f, 10f, 10f)
        val b = Rect(20f, 20f, 5f, 5f)
        assertNull(a.intersect(b))
    }

    @Test
    fun intersect_contained_rect_returns_contained() {
        val outer = Rect(0f, 0f, 100f, 100f)
        val inner = Rect(10f, 10f, 20f, 20f)
        assertEquals(inner, outer.intersect(inner))
    }

    @Test
    fun intersect_edge_touching_is_disjoint() {
        // Rects touching at right edge: a.right == b.x → zero-width overlap → null.
        val a = Rect(10f, 0f, 10f, 10f)
        val b = Rect(20f, 0f, 10f, 10f)
        assertNull(a.intersect(b))
    }

    @Test
    fun contains_inside_point() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertTrue(r.contains(Point(5f, 5f)))
    }

    @Test
    fun contains_origin_corner() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertTrue(r.contains(Point(0f, 0f)))
    }

    @Test
    fun contains_excludes_right_edge() {
        // Half-open convention: [x, x+width) × [y, y+height).
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(10f, 5f)))
    }

    @Test
    fun contains_excludes_bottom_edge() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(5f, 10f)))
    }

    @Test
    fun contains_excludes_outside_point() {
        val r = Rect(0f, 0f, 10f, 10f)
        assertFalse(r.contains(Point(15f, 5f)))
    }
}
