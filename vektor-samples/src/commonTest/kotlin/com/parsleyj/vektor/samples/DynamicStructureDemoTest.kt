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
        assertEquals(before.order.size + 1, after.order.size)
        assertEquals(
            total + 1,
            after.edited.current
                .nodeList()
                .size,
        )
        // The base rect and the existing circles survive; the root and the stack group are rebuilt.
        assertEquals(total - 2, after.edited.current.sharedNodeCount(after.edited.previous))
    }

    @Test
    fun remove_last_drops_the_frontmost_circle() {
        val before = buildStackState()
        val after = before.removeLast()
        assertEquals(before.order.dropLast(1), after.order)
        assertEquals(
            before.edited.current
                .nodeList()
                .size - 1,
            after.edited.current
                .nodeList()
                .size,
        )
    }

    @Test
    fun bring_to_front_moves_the_selected_circle_and_keeps_its_instance() {
        val before = buildStackState()
        val first = before.order.first()
        val after = before.select(first).bringToFront()
        assertEquals(first, after.order.last())
        val total =
            before.edited.current
                .nodeList()
                .size
        assertEquals(total - 2, after.edited.current.sharedNodeCount(after.edited.previous))
    }

    @Test
    fun bring_to_front_without_a_selection_changes_nothing() {
        val before = buildStackState()
        assertEquals(before.order, before.bringToFront().order)
    }
}
