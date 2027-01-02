package com.parsleyj.vektor.samples

import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.get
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
        assertFalse(actual = state.history.canUndo)
        assertEquals(expected = null, actual = state.transform.selected)
    }

    @Test
    fun a_body_drag_is_one_history_entry_recorded_on_release_not_per_move() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val pressed =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            (1..MOVE_COUNT).fold(initial = pressed) { acc, step ->
                reduceMiniEditor(
                    state = acc,
                    event =
                        pointer(
                            kind = SvgPointerKind.Move,
                            pointerId = POINTER,
                            position =
                                Point(
                                    x =
                                        PRESS.x + step,
                                    y = PRESS.y,
                                ),
                        ),
                    view = DOCUMENT_HANDLE_VIEW,
                )
            }
        assertEquals(expected = initial.history.entries.size, actual = moved.history.entries.size)
        val released =
            reduceMiniEditor(
                state = moved,
                event =
                    pointer(
                        kind = SvgPointerKind.Up,
                        pointerId = POINTER,
                        position =
                            Point(
                                x =
                                    PRESS.x + MOVE_COUNT,
                                y = PRESS.y,
                            ),
                    ),
                view = DOCUMENT_HANDLE_VIEW,
            )
        assertEquals(expected = initial.history.entries.size + 1, actual = released.history.entries.size)
    }

    @Test
    fun a_press_and_release_without_moving_records_nothing() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val pressed =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val released =
            reduceMiniEditor(
                state = pressed,
                event = pointer(kind = SvgPointerKind.Up, pointerId = POINTER, position = PRESS),
                view = DOCUMENT_HANDLE_VIEW,
            )
        assertEquals(expected = initial.history.entries.size, actual = released.history.entries.size)
    }

    @Test
    fun an_armed_add_places_and_selects_a_shape_and_disarms_the_tool() {
        val armed = armEditorTool(state = initialMiniEditorState(), kind = EditorShapeKind.Ellipse)
        val added =
            reduceMiniEditor(
                state = armed,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = null),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val id = assertNotNull(actual = added.transform.selected)
        assertEquals(expected = 3, actual = added.transform.shapes.size)
        assertEquals(expected = EditorShapeKind.Ellipse, actual = added.kinds[id])
        assertEquals(expected = null, actual = added.armed)
        assertEquals(expected = 2, actual = added.history.entries.size)
    }

    @Test
    fun delete_removes_the_selected_shape_and_undo_brings_it_back() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val selected =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val deleted = deleteSelected(state = selected)
        assertEquals(expected = 1, actual = deleted.transform.shapes.size)
        assertTrue(
            actual =
                deleted.transform.edited.current
                    .nodeList()
                    .none { it.nodeId == rect },
        )
        val restored = undoEditor(state = deleted)
        assertTrue(
            actual =
                restored.transform.edited.current
                    .nodeList()
                    .any { it.nodeId == rect },
        )
        assertEquals(expected = null, actual = restored.transform.selected)
    }

    @Test
    fun undo_after_a_move_restores_the_matrix_and_keeps_the_selection_with_its_handles() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val pressed =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            reduceMiniEditor(
                state = pressed,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position =
                            Point(
                                x =
                                    PRESS.x + MOVE_COUNT,
                                y = PRESS.y,
                            ),
                    ),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val released =
            reduceMiniEditor(
                state = moved,
                event =
                    pointer(
                        kind = SvgPointerKind.Up,
                        pointerId = POINTER,
                        position =
                            Point(
                                x =
                                    PRESS.x + MOVE_COUNT,
                                y = PRESS.y,
                            ),
                    ),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val undone = undoEditor(state = released)
        assertEquals(
            expected = Affine.identity(),
            actual =
                undone.transform.edited.current
                    .get(id = rect, attr = Attributes.Transform),
        )
        assertEquals(expected = rect, actual = undone.transform.selected)
        assertEquals(
            expected = HANDLE_COUNT,
            actual = screenHandles(state = undone.transform, toScreen = Affine.identity()).size,
        )
    }

    @Test
    fun duplicate_adds_an_offset_copy_with_a_fresh_id_and_selects_it() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val selected =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val duplicated = duplicateSelected(state = selected)
        val copy = assertNotNull(actual = duplicated.transform.selected)
        assertNotEquals(illegal = rect, actual = copy)
        assertEquals(
            expected = Affine.translate(tx = DUPLICATE_OFFSET, ty = DUPLICATE_OFFSET),
            actual =
                duplicated.transform.edited.current
                    .get(id = copy, attr = Attributes.Transform),
        )
        assertEquals(expected = EditorShapeKind.Rectangle, actual = duplicated.kinds[copy])
    }

    @Test
    fun a_swatch_fills_the_selection_and_undo_restores_the_old_fill() {
        val initial = initialMiniEditorState()
        val rect = rectOf(state = initial)
        val original =
            initial.transform.edited.current
                .get(id = rect, attr = Attributes.Style)
                .fill
        val selected =
            reduceMiniEditor(
                state = initial,
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val filled = setSelectedFill(state = selected, css = RED_CSS)
        assertEquals(
            expected = Paint.Solid(color = color(css = RED_CSS)),
            actual =
                filled.transform.edited.current
                    .get(id = rect, attr = Attributes.Style)
                    .fill,
        )
        assertEquals(
            expected = original,
            actual =
                undoEditor(state = filled)
                    .transform.edited.current
                    .get(id = rect, attr = Attributes.Style)
                    .fill,
        )
    }

    @Test
    fun a_new_edit_after_an_undo_clears_redo() {
        val initial = initialMiniEditorState()
        val selected =
            reduceMiniEditor(
                state = initial,
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = POINTER,
                        position = PRESS,
                        hit = rectOf(state = initial),
                    ),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val undone = undoEditor(state = setSelectedFill(state = selected, css = RED_CSS))
        assertTrue(actual = undone.history.canRedo)
        val fresh = setSelectedFill(state = undone, css = BLUE_CSS)
        assertFalse(actual = fresh.history.canRedo)
    }

    @Test
    fun selection_actions_do_nothing_without_a_selection() {
        val initial = initialMiniEditorState()
        assertSame(expected = initial, actual = deleteSelected(state = initial))
        assertSame(expected = initial, actual = duplicateSelected(state = initial))
        assertSame(expected = initial, actual = setSelectedFill(state = initial, css = RED_CSS))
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
            scrollDelta = Point(x = 0f, y = 0f),
            shift = false,
        )

    private companion object {
        const val POINTER: Long = 1L
        const val RECTANGLE_INDEX: Int = 0
        const val HANDLE_COUNT: Int = 9
        const val MOVE_COUNT: Int = 4
        const val RED_CSS: String = "#e74c3c"
        const val BLUE_CSS: String = "#3498db"
        val PRESS: Point = Point(x = 60f, y = 60f)
    }
}
