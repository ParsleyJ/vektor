package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals

/** Unit tests for the dynamic-structure demo's add, remove and bring-to-front edits. */
class DynamicStructureDemoTest {
    @Test
    fun add_appends_a_circle_and_keeps_every_untouched_node_instance() {
        val before = buildStackState()
        val total =
            before.edited.current
                .nodeList()
                .size
        val after = before.addCircle()
        assertEquals(expected = before.order.size + 1, actual = after.order.size)
        assertEquals(
            expected = total + 1,
            actual =
                after.edited.current
                    .nodeList()
                    .size,
        )
        // The base rect and the existing circles survive; the root and the stack group are rebuilt.
        assertEquals(
            expected = total - 2,
            actual = after.edited.current.sharedNodeCount(previous = after.edited.previous),
        )
    }

    @Test
    fun remove_last_drops_the_frontmost_circle() {
        val before = buildStackState()
        val after = before.removeLast()
        assertEquals(expected = before.order.dropLast(n = 1), actual = after.order)
        assertEquals(
            expected =
                before.edited.current
                    .nodeList()
                    .size - 1,
            actual =
                after.edited.current
                    .nodeList()
                    .size,
        )
    }

    @Test
    fun bring_to_front_moves_the_selected_circle_and_keeps_its_instance() {
        val before = buildStackState()
        val first = before.order.first()
        val after = before.select(id = first).bringToFront()
        assertEquals(expected = first, actual = after.order.last())
        val total =
            before.edited.current
                .nodeList()
                .size
        assertEquals(
            expected = total - 2,
            actual = after.edited.current.sharedNodeCount(previous = after.edited.previous),
        )
    }

    @Test
    fun bring_to_front_without_a_selection_changes_nothing() {
        val before = buildStackState()
        assertEquals(expected = before.order, actual = before.bringToFront().order)
    }
}
