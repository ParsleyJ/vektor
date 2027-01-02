package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.childNodes
import com.parsleyj.vektor.document.get
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Unit tests for the drag-and-drop reducer: selection, raising, translate writes and pointer ownership. */
class DragDropDemoTest {
    @Test
    fun press_on_a_shape_selects_it_and_raises_it_to_the_front() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val after =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        assertEquals(expected = target, actual = after.selected)
        assertEquals(
            expected = target,
            actual =
                after.edited.current.root.childNodes
                    .last()
                    .nodeId,
        )
    }

    @Test
    fun a_move_writes_the_pointer_offset_as_the_translate() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val moved =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_ONCE),
            )
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 5f),
            actual = moved.edited.current.get(id = target, attr = Attributes.Transform),
        )
    }

    @Test
    fun repeated_moves_replace_the_translate_instead_of_accumulating() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val once =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_ONCE),
            )
        val twice =
            reduceDrag(
                state = once,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_TWICE),
            )
        assertEquals(
            expected = Affine.translate(tx = 3f, ty = 4f),
            actual = twice.edited.current.get(id = target, attr = Attributes.Transform),
        )
    }

    @Test
    fun a_release_ends_the_drag_and_later_moves_are_ignored() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val moved =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_TWICE),
            )
        val released =
            reduceDrag(
                state = moved,
                event = event(kind = SvgPointerKind.Up, pointerId = POINTER, position = MOVED_TWICE),
            )
        val afterRelease =
            reduceDrag(
                state = released,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = FAR_AWAY),
            )
        assertEquals(
            expected = Affine.translate(tx = 3f, ty = 4f),
            actual = afterRelease.edited.current.get(id = target, attr = Attributes.Transform),
        )
    }

    @Test
    fun another_pointer_does_not_move_the_dragged_shape() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val other =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = OTHER_POINTER, position = FAR_AWAY),
            )
        assertEquals(
            expected = Affine.identity(),
            actual = other.edited.current.get(id = target, attr = Attributes.Transform),
        )
    }

    @Test
    fun a_new_drag_starts_from_the_translate_the_shape_already_has() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val moved =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_TWICE),
            )
        val released =
            reduceDrag(
                state = moved,
                event = event(kind = SvgPointerKind.Up, pointerId = POINTER, position = MOVED_TWICE),
            )
        val again =
            reduceDrag(
                state = released,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val nudged =
            reduceDrag(state = again, event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = NUDGED))
        assertEquals(
            expected = Affine.translate(tx = 7f, ty = 9f),
            actual = nudged.edited.current.get(id = target, attr = Attributes.Transform),
        )
    }

    @Test
    fun press_on_empty_space_deselects_and_restores_the_base_style() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val selected =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val deselected =
            reduceDrag(
                state = selected,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = null),
            )
        assertNull(actual = deselected.selected)
        assertNull(
            actual =
                deselected.edited.current
                    .get(id = target, attr = Attributes.Style)
                    .stroke,
        )
    }

    @Test
    fun a_move_rebuilds_only_the_root_and_the_dragged_shape() {
        val initial = buildDragState()
        val target = initial.shapes.first().nodeId
        val pressed =
            reduceDrag(
                state = initial,
                event = event(kind = SvgPointerKind.Down, pointerId = POINTER, position = PRESS, hit = target),
            )
        val moved =
            reduceDrag(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, pointerId = POINTER, position = MOVED_ONCE),
            )
        val total =
            moved.edited.current
                .nodeList()
                .size
        assertEquals(
            expected = total - 2,
            actual = moved.edited.current.sharedNodeCount(previous = moved.edited.previous),
        )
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
            scrollDelta = Point(x = 0f, y = 0f),
            shift = false,
        )

    private companion object {
        const val POINTER: Long = 1L
        const val OTHER_POINTER: Long = 2L
        val PRESS: Point = Point(x = 40f, y = 40f)
        val MOVED_ONCE: Point = Point(x = 50f, y = 45f)
        val MOVED_TWICE: Point = Point(x = 43f, y = 44f)
        val NUDGED: Point = Point(x = 44f, y = 45f)
        val FAR_AWAY: Point = Point(x = 200f, y = 200f)
    }
}
