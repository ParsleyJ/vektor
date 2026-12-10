package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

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
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val grab = handleLocalPoint(RECT_BOUNDS, HandleKind.SouthEast)
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, grab, hit = rect), DOCUMENT_HANDLE_VIEW)
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(130f, 120f)), DOCUMENT_HANDLE_VIEW)
        val matrix = moved.edited.current.get(rect, Attributes.Transform)
        assertNear(Point(30f, 40f), matrix.apply(Point(30f, 40f)))
        assertNear(Point(130f, 120f), matrix.apply(grab))
    }

    @Test
    fun dragging_the_rotate_handle_turns_the_rect_and_moves_the_handle_with_it() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, Point(65f, 20f), hit = null), DOCUMENT_HANDLE_VIEW)
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(110f, 65f)), DOCUMENT_HANDLE_VIEW)
        val matrix = moved.edited.current.get(rect, Attributes.Transform)
        assertNear(Point(110f, 65f), matrix.apply(Point(65f, 20f)))
        val rotate = screenHandles(moved, Affine.identity()).first { it.kind == HandleKind.Rotate }
        assertNear(Point(110f, 65f), rotate.centre)
    }

    @Test
    fun a_body_drag_moves_the_selected_rect_and_its_handles_together() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val pressed = reduceTransform(selected, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val moved = reduceTransform(pressed, event(SvgPointerKind.Move, Point(70f, 75f)), DOCUMENT_HANDLE_VIEW)
        assertEquals(Affine.translate(5f, 10f), moved.edited.current.get(rect, Attributes.Transform))
        val southEast = screenHandles(moved, Affine.identity()).first { it.kind == HandleKind.SouthEast }
        assertNear(Point(105f, 100f), southEast.centre)
    }

    @Test
    fun the_document_holds_only_the_real_shapes_after_select_and_drag() {
        val initial = buildTransformState()
        val before =
            initial.edited.current
                .nodeList()
                .map { it.nodeId }
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val moved = reduceTransform(selected, event(SvgPointerKind.Move, Point(70f, 75f)), DOCUMENT_HANDLE_VIEW)
        val released = reduceTransform(moved, event(SvgPointerKind.Up, Point(70f, 75f)), DOCUMENT_HANDLE_VIEW)
        assertEquals(
            before,
            released.edited.current
                .nodeList()
                .map { it.nodeId },
        )
    }

    @Test
    fun a_handle_is_picked_within_a_screen_space_slop_at_any_zoom() {
        val selected = buildTransformState().let { state -> state.select(state.shapes.first().nodeId) }
        val southEast = handleLocalPoint(RECT_BOUNDS, HandleKind.SouthEast)
        for (zoom in listOf(1f, 4f)) {
            val view = HandleView(Affine.scale(zoom, zoom), SLOP_PX)
            // NEAR_PX and FAR_PX screen pixels below-right of the handle, whatever the zoom.
            val near = Point(southEast.x + NEAR_PX / zoom, southEast.y + NEAR_PX / zoom)
            val far = Point(southEast.x + FAR_PX / zoom, southEast.y + FAR_PX / zoom)
            assertEquals(HandleKind.SouthEast, pickHandle(selected, view, near, overBody = false))
            assertNull(pickHandle(selected, view, far, overBody = false))
        }
    }

    @Test
    fun handles_stay_off_the_document_and_follow_the_zoom_only_in_position() {
        val state = buildTransformState().let { it.select(it.shapes.first().nodeId) }
        val handles1 = screenHandles(state, Affine.identity())
        val handles3 = screenHandles(state, Affine.scale(3f, 3f))
        assertEquals(handles1.map { it.kind }, handles3.map { it.kind })
        assertNear(Point(handles1[0].centre.x * 3f, handles1[0].centre.y * 3f), handles3[0].centre)
        assertEquals(
            buildTransformState()
                .edited.current
                .nodeList()
                .size,
            state.edited.current
                .nodeList()
                .size,
        )
    }

    @Test
    fun press_on_empty_space_removes_the_handles() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = reduceTransform(initial, event(SvgPointerKind.Down, RECT_BODY, hit = rect), DOCUMENT_HANDLE_VIEW)
        val deselected = reduceTransform(selected, event(SvgPointerKind.Down, Point(0f, 0f), hit = null), DOCUMENT_HANDLE_VIEW)
        assertNull(deselected.selected)
        assertTrue(screenHandles(deselected, Affine.identity()).isEmpty())
    }

    @Test
    fun over_the_body_a_press_just_beyond_the_capped_slop_drags_the_body() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = initial.select(rect)
        // The rect is 140 x 100 px on screen, so over its body a handle grabs within 25 px (2 x 12.5 units).
        val north = handleLocalPoint(RECT_BOUNDS, HandleKind.North)
        val beyond = reduceTransform(selected, event(SvgPointerKind.Down, Point(north.x, north.y + 13f), hit = rect), PHONE_VIEW)
        assertTranslating(beyond.gesture)
        val within = reduceTransform(selected, event(SvgPointerKind.Down, Point(north.x, north.y + 12f), hit = rect), PHONE_VIEW)
        assertResizing(within.gesture)
    }

    @Test
    fun a_shape_smaller_than_the_slop_can_still_be_dragged_by_its_body() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val tiny = Affine.translate(65f, 65f) * Affine.scale(TINY_SCALE, TINY_SCALE) * Affine.translate(-65f, -65f)
        val shrunk = initial.copy(edited = initial.edited.edit { doc -> doc.set(rect, Attributes.Transform, tiny) }).select(rect)
        val pressed = reduceTransform(shrunk, event(SvgPointerKind.Down, RECT_BODY, hit = rect), PHONE_VIEW)
        assertTranslating(pressed.gesture)
    }

    private fun assertTranslating(gesture: HandleGesture?) {
        when (gesture) {
            is TranslateGesture -> Unit

            is ResizeGesture,
            is RotateGesture,
            null,
            -> fail("expected a body drag but was $gesture")
        }
    }

    private fun assertResizing(gesture: HandleGesture?) {
        when (gesture) {
            is ResizeGesture -> Unit

            is TranslateGesture,
            is RotateGesture,
            null,
            -> fail("expected a resize but was $gesture")
        }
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
        const val SLOP_PX: Float = 24f
        const val TINY_SCALE: Float = 0.1f
        const val NEAR_PX: Float = 15f
        const val FAR_PX: Float = 20f

        /** A phone-like view: the 200-unit viewBox at 2 px per unit and a 24 dp slop at 2.625 px per dp. */
        val PHONE_VIEW: HandleView = HandleView(Affine.scale(2f, 2f), 63f)
        val BOX: Rect = Rect(10f, 20f, 80f, 40f)
        val RECT_BOUNDS: Rect = Rect(30f, 40f, 70f, 50f)
        val NORTH_WEST: Point = Point(10f, 20f)

        /**
         * The rect's centre. Under the identity test view (24-unit slop) every handle is at least 25 units
         * away, so a press here is a body press; (60, 60) would sit within the North handle's slop.
         */
        val RECT_BODY: Point = Point(65f, 65f)
    }
}
