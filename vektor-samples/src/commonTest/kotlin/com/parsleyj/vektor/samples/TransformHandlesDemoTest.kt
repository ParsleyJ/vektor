package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.get
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for the transform-handles maths and reducer: scaling about the opposite side, aspect
 * lock, one-axis edges, the rotate turn about the centre and the body translate.
 */
class TransformHandlesDemoTest {
    @Test
    fun a_corner_resize_on_a_rotated_box_keeps_the_opposite_corner_fixed() {
        val start = Affine.rotate(ROTATION, 50f, 40f) * Affine.translate(5f, 7f)
        val target = start.apply(Point(150f, 130f))
        val resized = resizedMatrix(start, BOX, HandleKind.SouthEast, target, keepAspect = false)
        assertNear(start.apply(NORTH_WEST), resized.apply(NORTH_WEST))
        assertNear(target, resized.apply(handleLocalPoint(BOX, HandleKind.SouthEast)))
    }

    @Test
    fun shift_on_a_corner_gives_equal_factors_taken_from_the_larger_axis() {
        val factors =
            scaleFactors(
                anchor = NORTH_WEST,
                handle = Point(90f, 60f),
                target = Point(150f, 130f),
                kind = HandleKind.SouthEast,
                keepAspect = true,
            )
        assertEquals(factors.sx, factors.sy)
        assertNear(Point(LARGER_FACTOR, LARGER_FACTOR), Point(factors.sx, factors.sy))
    }

    @Test
    fun an_edge_handle_stretches_only_its_own_axis() {
        val factors =
            scaleFactors(
                anchor = Point(10f, 40f),
                handle = Point(90f, 40f),
                target = Point(130f, 80f),
                kind = HandleKind.East,
                keepAspect = false,
            )
        assertEquals(1f, factors.sy)
        assertTrue(abs(factors.sx - EDGE_FACTOR) < TOLERANCE)
    }

    @Test
    fun a_resize_onto_its_own_anchor_stays_non_singular() {
        val factors =
            scaleFactors(
                anchor = NORTH_WEST,
                handle = Point(90f, 60f),
                target = NORTH_WEST,
                kind = HandleKind.SouthEast,
                keepAspect = false,
            )
        assertTrue(abs(factors.sx) >= MIN_SCALE_FACTOR)
        assertTrue(abs(factors.sy) >= MIN_SCALE_FACTOR)
    }

    @Test
    fun the_rotate_handle_turns_the_shape_about_its_centre() {
        val centre = Point(65f, 65f)
        val rotated = rotatedMatrix(Affine.identity(), centre, Point(65f, 20f), Point(110f, 65f))
        assertNear(centre, rotated.apply(centre))
        assertNear(Point(110f, 65f), rotated.apply(Point(65f, 20f)))
    }

    @Test
    fun the_rotate_handle_sits_above_the_top_middle() {
        assertNear(Point(65f, 20f), handleLocalPoint(RECT_BOUNDS, HandleKind.Rotate))
    }

    @Test
    fun the_body_drag_adds_the_pointer_offset_to_the_matrix() {
        val moved = translatedMatrix(Affine.identity(), Point(60f, 60f), Point(70f, 75f))
        assertNear(Point(40f, 55f), moved.apply(Point(30f, 40f)))
    }

    @Test
    fun dragging_the_south_east_handle_resizes_the_selected_rect_through_the_reducer() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect))
        val handle = selected.handles.first { it.kind == HandleKind.SouthEast }
        val grab = handleLocalPoint(RECT_BOUNDS, HandleKind.SouthEast)
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, grab, hit = handle.node.nodeId))
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(130f, 120f)))
        val matrix = moved.edited.current.get(rect, Attributes.Transform)
        assertNear(Point(30f, 40f), matrix.apply(Point(30f, 40f)))
        assertNear(Point(130f, 120f), matrix.apply(grab))
    }

    @Test
    fun dragging_the_rotate_handle_turns_the_rect_and_moves_the_handle_with_it() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect))
        val handle = selected.handles.first { it.kind == HandleKind.Rotate }
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, Point(65f, 20f), hit = handle.node.nodeId))
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(110f, 65f)))
        val matrix = moved.edited.current.get(rect, Attributes.Transform)
        assertNear(Point(110f, 65f), matrix.apply(Point(65f, 20f)))
        val handleMatrix = moved.edited.current.get(handle.node.nodeId, Attributes.Transform)
        assertNear(Point(110f, 65f), Point(handleMatrix.e, handleMatrix.f))
    }

    @Test
    fun a_body_drag_moves_the_selected_rect_and_its_handles_together() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect))
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, RECT_BODY, hit = rect))
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(70f, 75f)))
        assertEquals(Affine.translate(10f, 15f), moved.edited.current.get(rect, Attributes.Transform))
        val southEast = selected.handles.first { it.kind == HandleKind.SouthEast }
        val handleMatrix = moved.edited.current.get(southEast.node.nodeId, Attributes.Transform)
        assertNear(Point(110f, 105f), Point(handleMatrix.e, handleMatrix.f))
    }

    @Test
    fun press_on_empty_space_removes_the_handles() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect))
        val deselected = reduceTransform(selected, event(SvgPointerKind.Down, Point(0f, 0f), hit = null))
        assertNull(deselected.selected)
        assertTrue(deselected.handles.isEmpty())
    }

    private fun event(
        kind: SvgPointerKind,
        position: Point,
        hit: NodeId? = null,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = kind,
            pointerId = POINTER,
            position = position,
            viewBox = fullViewBox(),
            hit = hit,
            scrollDelta = Point(0f, 0f),
            shift = false,
        )

    private fun assertNear(
        expected: Point,
        actual: Point,
    ) {
        assertTrue(
            abs(expected.x - actual.x) < TOLERANCE && abs(expected.y - actual.y) < TOLERANCE,
            "expected $expected but was $actual",
        )
    }

    private companion object {
        const val POINTER: Long = 1L
        const val ROTATION: Float = 0.6f
        const val TOLERANCE: Float = 1e-3f
        const val EDGE_FACTOR: Float = 1.5f
        const val LARGER_FACTOR: Float = 2.75f
        val BOX: Rect = Rect(10f, 20f, 80f, 40f)
        val RECT_BOUNDS: Rect = Rect(30f, 40f, 70f, 50f)
        val NORTH_WEST: Point = Point(10f, 20f)
        val RECT_BODY: Point = Point(60f, 60f)
    }
}
