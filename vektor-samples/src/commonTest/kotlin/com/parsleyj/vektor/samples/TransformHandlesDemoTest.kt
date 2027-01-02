package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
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
        val start = Affine.rotate(radians = ROTATION, cx = 50f, cy = 40f) * Affine.translate(tx = 5f, ty = 7f)
        val target = start.apply(p = Point(x = 150f, y = 130f))
        val resized =
            resizedMatrix(
                start = start,
                bounds = BOX,
                kind = HandleKind.SouthEast,
                pointer = target,
                keepAspect = false,
            )
        assertNear(expected = start.apply(p = NORTH_WEST), actual = resized.apply(p = NORTH_WEST))
        assertNear(
            expected = target,
            actual = resized.apply(p = handleLocalPoint(bounds = BOX, kind = HandleKind.SouthEast)),
        )
    }

    @Test
    fun shift_on_a_corner_gives_equal_factors_taken_from_the_larger_axis() {
        val factors =
            scaleFactors(
                anchor = NORTH_WEST,
                handle = Point(x = 90f, y = 60f),
                target = Point(x = 150f, y = 130f),
                kind = HandleKind.SouthEast,
                keepAspect = true,
            )
        assertEquals(expected = factors.sx, actual = factors.sy)
        assertNear(
            expected = Point(x = LARGER_FACTOR, y = LARGER_FACTOR),
            actual = Point(x = factors.sx, y = factors.sy),
        )
    }

    @Test
    fun an_edge_handle_stretches_only_its_own_axis() {
        val factors =
            scaleFactors(
                anchor = Point(x = 10f, y = 40f),
                handle = Point(x = 90f, y = 40f),
                target = Point(x = 130f, y = 80f),
                kind = HandleKind.East,
                keepAspect = false,
            )
        assertEquals(expected = 1f, actual = factors.sy)
        assertTrue(actual = abs(x = factors.sx - EDGE_FACTOR) < TOLERANCE)
    }

    @Test
    fun a_resize_onto_its_own_anchor_stays_non_singular() {
        val factors =
            scaleFactors(
                anchor = NORTH_WEST,
                handle = Point(x = 90f, y = 60f),
                target = NORTH_WEST,
                kind = HandleKind.SouthEast,
                keepAspect = false,
            )
        assertTrue(actual = abs(x = factors.sx) >= MIN_SCALE_FACTOR)
        assertTrue(actual = abs(x = factors.sy) >= MIN_SCALE_FACTOR)
    }

    @Test
    fun the_rotate_handle_turns_the_shape_about_its_centre() {
        val centre = Point(x = 65f, y = 65f)
        val rotated =
            rotatedMatrix(
                start = Affine.identity(),
                centre = centre,
                startPointer = Point(x = 65f, y = 20f),
                pointer = Point(x = 110f, y = 65f),
            )
        assertNear(expected = centre, actual = rotated.apply(p = centre))
        assertNear(expected = Point(x = 110f, y = 65f), actual = rotated.apply(p = Point(x = 65f, y = 20f)))
    }

    @Test
    fun the_rotate_handle_sits_above_the_top_middle() {
        assertNear(
            expected = Point(x = 65f, y = 20f),
            actual = handleLocalPoint(bounds = RECT_BOUNDS, kind = HandleKind.Rotate),
        )
    }

    @Test
    fun the_body_drag_adds_the_pointer_offset_to_the_matrix() {
        val moved =
            translatedMatrix(
                start = Affine.identity(),
                startPointer = Point(x = 60f, y = 60f),
                pointer = Point(x = 70f, y = 75f),
            )
        assertNear(expected = Point(x = 40f, y = 55f), actual = moved.apply(p = Point(x = 30f, y = 40f)))
    }

    @Test
    fun dragging_the_south_east_handle_resizes_the_selected_rect_through_the_reducer() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected =
            reduceTransform(
                state = initial,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val grab = handleLocalPoint(bounds = RECT_BOUNDS, kind = HandleKind.SouthEast)
        val pressed =
            reduceTransform(
                state = selected,
                event = event(kind = SvgPointerKind.Down, position = grab, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            reduceTransform(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, position = Point(x = 130f, y = 120f)),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val matrix = moved.edited.current.get(id = rect, attr = Attributes.Transform)
        assertNear(expected = Point(x = 30f, y = 40f), actual = matrix.apply(p = Point(x = 30f, y = 40f)))
        assertNear(expected = Point(x = 130f, y = 120f), actual = matrix.apply(p = grab))
    }

    @Test
    fun dragging_the_rotate_handle_turns_the_rect_and_moves_the_handle_with_it() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected =
            reduceTransform(
                state = initial,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val pressed =
            reduceTransform(
                state = selected,
                event = event(kind = SvgPointerKind.Down, position = Point(x = 65f, y = 20f), hit = null),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            reduceTransform(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, position = Point(x = 110f, y = 65f)),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val matrix = moved.edited.current.get(id = rect, attr = Attributes.Transform)
        assertNear(expected = Point(x = 110f, y = 65f), actual = matrix.apply(p = Point(x = 65f, y = 20f)))
        val rotate = screenHandles(state = moved, toScreen = Affine.identity()).first { it.kind == HandleKind.Rotate }
        assertNear(expected = Point(x = 110f, y = 65f), actual = rotate.centre)
    }

    @Test
    fun a_body_drag_moves_the_selected_rect_and_its_handles_together() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected =
            reduceTransform(
                state = initial,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val pressed =
            reduceTransform(
                state = selected,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            reduceTransform(
                state = pressed,
                event = event(kind = SvgPointerKind.Move, position = Point(x = 70f, y = 75f)),
                view = DOCUMENT_HANDLE_VIEW,
            )
        assertEquals(
            expected = Affine.translate(tx = 5f, ty = 10f),
            actual = moved.edited.current.get(id = rect, attr = Attributes.Transform),
        )
        val southEast =
            screenHandles(state = moved, toScreen = Affine.identity()).first {
                it.kind ==
                    HandleKind.SouthEast
            }
        assertNear(expected = Point(x = 105f, y = 100f), actual = southEast.centre)
    }

    @Test
    fun the_document_holds_only_the_real_shapes_after_select_and_drag() {
        val initial = buildTransformState()
        val before =
            initial.edited.current
                .nodeList()
                .map { it.nodeId }
        val rect = initial.shapes.first().nodeId
        val selected =
            reduceTransform(
                state = initial,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val moved =
            reduceTransform(
                state = selected,
                event = event(kind = SvgPointerKind.Move, position = Point(x = 70f, y = 75f)),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val released =
            reduceTransform(
                state = moved,
                event = event(kind = SvgPointerKind.Up, position = Point(x = 70f, y = 75f)),
                view = DOCUMENT_HANDLE_VIEW,
            )
        assertEquals(
            expected = before,
            actual =
                released.edited.current
                    .nodeList()
                    .map { it.nodeId },
        )
    }

    @Test
    fun a_handle_is_picked_within_a_screen_space_slop_at_any_zoom() {
        val selected = buildTransformState().let { state -> state.select(next = state.shapes.first().nodeId) }
        val southEast = handleLocalPoint(bounds = RECT_BOUNDS, kind = HandleKind.SouthEast)
        for (zoom in listOf(1f, 4f)) {
            val view = HandleView(toScreen = Affine.scale(sx = zoom, sy = zoom), slopPx = SLOP_PX)
            // NEAR_PX and FAR_PX screen pixels below-right of the handle, whatever the zoom.
            val near = Point(x = southEast.x + NEAR_PX / zoom, y = southEast.y + NEAR_PX / zoom)
            val far = Point(x = southEast.x + FAR_PX / zoom, y = southEast.y + FAR_PX / zoom)
            assertEquals(
                expected = HandleKind.SouthEast,
                actual = pickHandle(state = selected, view = view, position = near, overBody = false),
            )
            assertNull(actual = pickHandle(state = selected, view = view, position = far, overBody = false))
        }
    }

    @Test
    fun handles_stay_off_the_document_and_follow_the_zoom_only_in_position() {
        val state = buildTransformState().let { it.select(next = it.shapes.first().nodeId) }
        val handles1 = screenHandles(state = state, toScreen = Affine.identity())
        val handles3 = screenHandles(state = state, toScreen = Affine.scale(sx = 3f, sy = 3f))
        assertEquals(expected = handles1.map { it.kind }, actual = handles3.map { it.kind })
        assertNear(
            expected = Point(x = handles1[0].centre.x * 3f, y = handles1[0].centre.y * 3f),
            actual = handles3[0].centre,
        )
        assertEquals(
            expected =
                buildTransformState()
                    .edited.current
                    .nodeList()
                    .size,
            actual =
                state.edited.current
                    .nodeList()
                    .size,
        )
    }

    @Test
    fun press_on_empty_space_removes_the_handles() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected =
            reduceTransform(
                state = initial,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = DOCUMENT_HANDLE_VIEW,
            )
        val deselected =
            reduceTransform(
                state = selected,
                event = event(kind = SvgPointerKind.Down, position = Point(x = 0f, y = 0f), hit = null),
                view = DOCUMENT_HANDLE_VIEW,
            )
        assertNull(actual = deselected.selected)
        assertTrue(actual = screenHandles(state = deselected, toScreen = Affine.identity()).isEmpty())
    }

    @Test
    fun over_the_body_a_press_just_beyond_the_capped_slop_drags_the_body() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val selected = initial.select(next = rect)
        // The rect is 140 x 100 px on screen, so over its body a handle grabs within 25 px (2 x 12.5 units).
        val north = handleLocalPoint(bounds = RECT_BOUNDS, kind = HandleKind.North)
        val beyond =
            reduceTransform(
                state = selected,
                event =
                    event(
                        kind = SvgPointerKind.Down,
                        position =
                            Point(
                                x = north.x,
                                y =
                                    north.y + 13f,
                            ),
                        hit = rect,
                    ),
                view = PHONE_VIEW,
            )
        assertTranslating(gesture = beyond.gesture)
        val within =
            reduceTransform(
                state = selected,
                event =
                    event(
                        kind = SvgPointerKind.Down,
                        position =
                            Point(
                                x = north.x,
                                y =
                                    north.y + 12f,
                            ),
                        hit = rect,
                    ),
                view = PHONE_VIEW,
            )
        assertResizing(gesture = within.gesture)
    }

    @Test
    fun a_shape_smaller_than_the_slop_can_still_be_dragged_by_its_body() {
        val initial = buildTransformState()
        val rect = initial.shapes.first().nodeId
        val tiny =
            Affine.translate(tx = 65f, ty = 65f) * Affine.scale(sx = TINY_SCALE, sy = TINY_SCALE) *
                Affine.translate(tx = -65f, ty = -65f)
        val shrunk =
            initial
                .copy(
                    edited =
                        initial.edited.edit { doc ->
                            doc.set(id = rect, attr = Attributes.Transform, value = tiny)
                        },
                ).select(next = rect)
        val pressed =
            reduceTransform(
                state = shrunk,
                event = event(kind = SvgPointerKind.Down, position = RECT_BODY, hit = rect),
                view = PHONE_VIEW,
            )
        assertTranslating(gesture = pressed.gesture)
    }

    private fun assertTranslating(gesture: HandleGesture?) {
        when (gesture) {
            is TranslateGesture -> Unit

            is ResizeGesture,
            is RotateGesture,
            null,
            -> fail(message = "expected a body drag but was $gesture")
        }
    }

    private fun assertResizing(gesture: HandleGesture?) {
        when (gesture) {
            is ResizeGesture -> Unit

            is TranslateGesture,
            is RotateGesture,
            null,
            -> fail(message = "expected a resize but was $gesture")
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
            scrollDelta = Point(x = 0f, y = 0f),
            shift = false,
        )

    private fun assertNear(
        expected: Point,
        actual: Point,
    ) {
        assertTrue(
            actual = abs(x = expected.x - actual.x) < TOLERANCE && abs(x = expected.y - actual.y) < TOLERANCE,
            message = "expected $expected but was $actual",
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
        val PHONE_VIEW: HandleView = HandleView(toScreen = Affine.scale(sx = 2f, sy = 2f), slopPx = 63f)
        val BOX: Rect = Rect(x = 10f, y = 20f, width = 80f, height = 40f)
        val RECT_BOUNDS: Rect = Rect(x = 30f, y = 40f, width = 70f, height = 50f)
        val NORTH_WEST: Point = Point(x = 10f, y = 20f)

        /**
         * The rect's centre. Under the identity test view (24-unit slop) every handle is at least 25 units
         * away, so a press here is a body press; (60, 60) would sit within the North handle's slop.
         */
        val RECT_BODY: Point = Point(x = 65f, y = 65f)
    }
}
