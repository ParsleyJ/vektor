package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Unit tests for the undo/redo timeline: stepping both ways, the clamp at each end, and truncation. */
class EditorHistoryTest {
    @Test
    fun a_new_history_has_one_present_entry_and_nothing_to_undo_or_redo() {
        val history = historyOf("a")
        assertEquals("a", history.present)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun undo_and_redo_step_through_the_pushed_snapshots() {
        val history = historyOf("a").push("b").push("c")
        val undone = history.undo().undo()
        assertEquals("a", undone.present)
        assertTrue(undone.canRedo)
        assertEquals("b", undone.redo().present)
        assertEquals("c", undone.redo().redo().present)
    }

    @Test
    fun undo_at_the_start_and_redo_at_the_end_change_nothing() {
        val history = historyOf("a").push("b")
        assertEquals(history, history.redo())
        assertEquals(history.undo().undo(), history.undo().undo().undo())
    }

    @Test
    fun a_push_after_an_undo_discards_the_entries_that_could_have_been_redone() {
        val branched =
            historyOf("a")
                .push("b")
                .push("c")
                .undo()
                .push("d")
        assertEquals("d", branched.present)
        assertFalse(branched.canRedo)
        assertEquals(listOf("a", "b", "d"), branched.entries)
    }
}
