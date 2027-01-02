package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Unit tests for the undo/redo timeline: stepping both ways, the clamp at each end, and truncation. */
class EditorHistoryTest {
    @Test
    fun a_new_history_has_one_present_entry_and_nothing_to_undo_or_redo() {
        val history = historyOf(initial = "a")
        assertEquals(expected = "a", actual = history.present)
        assertFalse(actual = history.canUndo)
        assertFalse(actual = history.canRedo)
    }

    @Test
    fun undo_and_redo_step_through_the_pushed_snapshots() {
        val history = historyOf(initial = "a").push(snapshot = "b").push(snapshot = "c")
        val undone = history.undo().undo()
        assertEquals(expected = "a", actual = undone.present)
        assertTrue(actual = undone.canRedo)
        assertEquals(expected = "b", actual = undone.redo().present)
        assertEquals(expected = "c", actual = undone.redo().redo().present)
    }

    @Test
    fun undo_at_the_start_and_redo_at_the_end_change_nothing() {
        val history = historyOf(initial = "a").push(snapshot = "b")
        assertEquals(expected = history, actual = history.redo())
        assertEquals(expected = history.undo().undo(), actual = history.undo().undo().undo())
    }

    @Test
    fun a_push_after_an_undo_discards_the_entries_that_could_have_been_redone() {
        val branched =
            historyOf(initial = "a")
                .push(snapshot = "b")
                .push(snapshot = "c")
                .undo()
                .push(snapshot = "d")
        assertEquals(expected = "d", actual = branched.present)
        assertFalse(actual = branched.canRedo)
        assertEquals(expected = listOf("a", "b", "d"), actual = branched.entries)
    }
}
