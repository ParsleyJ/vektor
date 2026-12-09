package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.childNodes
import com.parsleyj.vektor.get
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Unit tests for the drag-and-drop reducer: selection, raising, translate writes and pointer ownership. */
class DragDropDemoTest {
    @Test
    fun press_on_a_shape_selects_it_and_raises_it_to_the_front() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val after = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        assertEquals(target, after.selected)
        assertEquals(
            target,
            after.edited.current.root.childNodes
                .last()
                .nodeId,
        )
    }

    @Test
    fun a_move_writes_the_pointer_offset_as_the_translate() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val moved = reduceDrag(pressed, event(SvgPointerKind.Move, POINTER, MOVED_ONCE))
        assertEquals(Affine.translate(10f, 5f), moved.edited.current.get(target, Attributes.Transform))
    }

    @Test
    fun repeated_moves_replace_the_translate_instead_of_accumulating() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val once = reduceDrag(pressed, event(SvgPointerKind.Move, POINTER, MOVED_ONCE))
        val twice = reduceDrag(once, event(SvgPointerKind.Move, POINTER, MOVED_TWICE))
        assertEquals(Affine.translate(3f, 4f), twice.edited.current.get(target, Attributes.Transform))
    }

    @Test
    fun a_release_ends_the_drag_and_later_moves_are_ignored() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val moved = reduceDrag(pressed, event(SvgPointerKind.Move, POINTER, MOVED_TWICE))
        val released = reduceDrag(moved, event(SvgPointerKind.Up, POINTER, MOVED_TWICE))
        val afterRelease = reduceDrag(released, event(SvgPointerKind.Move, POINTER, FAR_AWAY))
        assertEquals(Affine.translate(3f, 4f), afterRelease.edited.current.get(target, Attributes.Transform))
    }

    @Test
    fun another_pointer_does_not_move_the_dragged_shape() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val other = reduceDrag(pressed, event(SvgPointerKind.Move, OTHER_POINTER, FAR_AWAY))
        assertEquals(Affine.identity(), other.edited.current.get(target, Attributes.Transform))
    }

    @Test
    fun a_new_drag_starts_from_the_translate_the_shape_already_has() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val moved = reduceDrag(pressed, event(SvgPointerKind.Move, POINTER, MOVED_TWICE))
        val released = reduceDrag(moved, event(SvgPointerKind.Up, POINTER, MOVED_TWICE))
        val again = reduceDrag(released, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val nudged = reduceDrag(again, event(SvgPointerKind.Move, POINTER, NUDGED))
        assertEquals(Affine.translate(7f, 9f), nudged.edited.current.get(target, Attributes.Transform))
    }

    @Test
    fun press_on_empty_space_deselects_and_restores_the_base_style() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val selected = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val deselected = reduceDrag(selected, event(SvgPointerKind.Down, POINTER, PRESS, hit = null))
        assertNull(deselected.selected)
        assertNull(
            deselected.edited.current
                .get(target, Attributes.Style)
                .stroke,
        )
    }

    @Test
    fun a_move_rebuilds_only_the_root_and_the_dragged_shape() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed = reduceDrag(initial, event(SvgPointerKind.Down, POINTER, PRESS, hit = target))
        val moved = reduceDrag(pressed, event(SvgPointerKind.Move, POINTER, MOVED_ONCE))
        val total =
            moved.edited.current
                .nodeList()
                .size
        assertEquals(total - 2, moved.edited.current.sharedNodeCount(moved.edited.previous))
    }

    private fun event(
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
        const val OTHER_POINTER: Long = 2L
        val PRESS: Point = Point(40f, 40f)
        val MOVED_ONCE: Point = Point(50f, 45f)
        val MOVED_TWICE: Point = Point(43f, 44f)
        val NUDGED: Point = Point(44f, 45f)
        val FAR_AWAY: Point = Point(200f, 200f)
    }
}
