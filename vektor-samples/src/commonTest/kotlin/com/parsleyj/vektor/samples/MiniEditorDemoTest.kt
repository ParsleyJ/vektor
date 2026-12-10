package com.parsleyj.vektor.samples

import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.get
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Unit tests for the mini editor: one history entry per gesture, the add, delete, duplicate and fill
 * actions, and undo and redo restoring both the document and the selection.
 */
class MiniEditorDemoTest {
    @Test
    fun a_fresh_editor_has_nothing_to_undo_and_no_selection() {
        val state = initialMiniEditorState()
        assertFalse(state.history.canUndo)
        assertEquals(null, state.transform.selected)
    }

    @Test
    fun a_body_drag_is_one_history_entry_recorded_on_release_not_per_move() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val pressed = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val moved =
            (1..MOVE_COUNT).fold(pressed) { acc, step ->
                reduceMiniEditor(acc, pointer(SvgPointerKind.Move, POINTER, Point(PRESS.x + step, PRESS.y)), DOCUMENT_HANDLE_VIEW)
            }
        assertEquals(initial.history.entries.size, moved.history.entries.size)
        val released =
            reduceMiniEditor(moved, pointer(SvgPointerKind.Up, POINTER, Point(PRESS.x + MOVE_COUNT, PRESS.y)), DOCUMENT_HANDLE_VIEW)
        assertEquals(initial.history.entries.size + 1, released.history.entries.size)
    }

    @Test
    fun a_press_and_release_without_moving_records_nothing() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val pressed = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val released = reduceMiniEditor(pressed, pointer(SvgPointerKind.Up, POINTER, PRESS), DOCUMENT_HANDLE_VIEW)
        assertEquals(initial.history.entries.size, released.history.entries.size)
    }

    @Test
    fun an_armed_add_places_and_selects_a_shape_and_disarms_the_tool() {
        val armed = armEditorTool(initialMiniEditorState(), EditorShapeKind.Ellipse)
        val added = reduceMiniEditor(armed, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = null), DOCUMENT_HANDLE_VIEW)
        val id = assertNotNull(added.transform.selected)
        assertEquals(3, added.transform.shapes.size)
        assertEquals(EditorShapeKind.Ellipse, added.kinds[id])
        assertEquals(null, added.armed)
        assertEquals(2, added.history.entries.size)
    }

    @Test
    fun delete_removes_the_selected_shape_and_undo_brings_it_back() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val selected = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val deleted = deleteSelected(selected)
        assertEquals(1, deleted.transform.shapes.size)
        assertTrue(
            deleted.transform.edited.current
                .nodeList()
                .none { it.nodeId == rect },
        )
        val restored = undoEditor(deleted)
        assertTrue(
            restored.transform.edited.current
                .nodeList()
                .any { it.nodeId == rect },
        )
        assertEquals(null, restored.transform.selected)
    }

    @Test
    fun undo_after_a_move_restores_the_matrix_and_keeps_the_selection_with_its_handles() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val pressed = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val moved =
            reduceMiniEditor(pressed, pointer(SvgPointerKind.Move, POINTER, Point(PRESS.x + MOVE_COUNT, PRESS.y)), DOCUMENT_HANDLE_VIEW)
        val released =
            reduceMiniEditor(moved, pointer(SvgPointerKind.Up, POINTER, Point(PRESS.x + MOVE_COUNT, PRESS.y)), DOCUMENT_HANDLE_VIEW)
        val undone = undoEditor(released)
        assertEquals(
            Affine.identity(),
            undone.transform.edited.current
                .get(rect, Attributes.Transform),
        )
        assertEquals(rect, undone.transform.selected)
        assertEquals(HANDLE_COUNT, screenHandles(undone.transform, Affine.identity()).size)
    }

    @Test
    fun duplicate_adds_an_offset_copy_with_a_fresh_id_and_selects_it() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val selected = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val duplicated = duplicateSelected(selected)
        val copy = assertNotNull(duplicated.transform.selected)
        assertNotEquals(rect, copy)
        assertEquals(
            Affine.translate(DUPLICATE_OFFSET, DUPLICATE_OFFSET),
            duplicated.transform.edited.current
                .get(copy, Attributes.Transform),
        )
        assertEquals(EditorShapeKind.Rectangle, duplicated.kinds[copy])
    }

    @Test
    fun a_swatch_fills_the_selection_and_undo_restores_the_old_fill() {
        val initial = initialMiniEditorState()
        val rect = rectOf(initial)
        val original =
            initial.transform.edited.current
                .get(rect, Attributes.Style)
                .fill
        val selected = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rect), DOCUMENT_HANDLE_VIEW)
        val filled = setSelectedFill(selected, RED_CSS)
        assertEquals(
            Paint.Solid(color(RED_CSS)),
            filled.transform.edited.current
                .get(rect, Attributes.Style)
                .fill,
        )
        assertEquals(
            original,
            undoEditor(filled)
                .transform.edited.current
                .get(rect, Attributes.Style)
                .fill,
        )
    }

    @Test
    fun a_new_edit_after_an_undo_clears_redo() {
        val initial = initialMiniEditorState()
        val selected = reduceMiniEditor(initial, pointer(SvgPointerKind.Down, POINTER, PRESS, hit = rectOf(initial)), DOCUMENT_HANDLE_VIEW)
        val undone = undoEditor(setSelectedFill(selected, RED_CSS))
        assertTrue(undone.history.canRedo)
        val fresh = setSelectedFill(undone, BLUE_CSS)
        assertFalse(fresh.history.canRedo)
    }

    @Test
    fun selection_actions_do_nothing_without_a_selection() {
        val initial = initialMiniEditorState()
        assertSame(initial, deleteSelected(initial))
        assertSame(initial, duplicateSelected(initial))
        assertSame(initial, setSelectedFill(initial, RED_CSS))
    }

    private fun rectOf(state: MiniEditorState): NodeId = state.transform.shapes[RECTANGLE_INDEX].nodeId

    private fun pointer(
        kind: SvgPointerKind,
        pointerId: Long,
        position: Point,
        hit: NodeId? = null,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = kind,
            pointerId = pointerId,
            position = position,
            viewBox = fullViewBox(),
            hit = hit,
            scrollDelta = Point(0f, 0f),
            shift = false,
        )

    private companion object {
        const val POINTER: Long = 1L
        const val RECTANGLE_INDEX: Int = 0
        const val HANDLE_COUNT: Int = 9
        const val MOVE_COUNT: Int = 4
        const val RED_CSS: String = "#e74c3c"
        const val BLUE_CSS: String = "#3498db"
        val PRESS: Point = Point(60f, 60f)
    }
}
