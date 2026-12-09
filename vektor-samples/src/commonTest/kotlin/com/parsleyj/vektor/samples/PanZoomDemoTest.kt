package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.childNodes
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Unit tests for the pan-and-zoom viewer: pan deltas, wheel zoom about a point, pinch about the
 * midpoint, the zoom limits, and the feedback case where each event is read under the viewBox the
 * previous event left behind.
 */
class PanZoomDemoTest {
    @Test
    fun a_drag_pans_the_content_with_the_pointer() {
        val frame = fullViewBox()
        val pressed = reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val moved = reducePanZoom(pressed, frame, pointer(SvgPointerKind.Move, POINTER, Point(110f, 105f)))
        assertEquals(Rect(-10f, -5f, REACTIVE_VIEWBOX_SIZE, REACTIVE_VIEWBOX_SIZE), moved.viewBox)
    }

    @Test
    fun two_moves_read_under_the_same_frame_pan_by_the_finger_displacement_once() {
        val frame = fullViewBox()
        val pressed = reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val first = reducePanZoom(pressed, frame, pointer(SvgPointerKind.Move, POINTER, Point(110f, 100f)))
        val second = reducePanZoom(first, frame, pointer(SvgPointerKind.Move, POINTER, Point(120f, 100f)))
        assertNear(Point(-20f, 0f), Point(second.viewBox.x, second.viewBox.y))
    }

    @Test
    fun a_wheel_zoom_keeps_the_document_point_under_the_pointer_stationary() {
        val frame = fullViewBox()
        val panned =
            reducePanZoom(
                reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f))),
                frame,
                pointer(SvgPointerKind.Move, POINTER, Point(140f, 100f)),
            )
        val screen = Point(60f, 40f)
        val zoomed = reducePanZoom(panned, frame, wheel(docAt(screen, frame), WHEEL_DELTA))
        assertTrue(zoomOf(zoomed.viewBox) > zoomOf(panned.viewBox), "scrolling up must zoom in")
        assertNear(docAt(screen, panned.viewBox), docAt(screen, zoomed.viewBox))
    }

    @Test
    fun a_pinch_read_under_the_same_frame_scales_by_the_finger_distance_ratio() {
        val frame = fullViewBox()
        val down = reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, PINCH_LEFT))
        val twoDown = reducePanZoom(down, frame, pointer(SvgPointerKind.Down, OTHER_POINTER, PINCH_RIGHT))
        val leftMoved = reducePanZoom(twoDown, frame, pointer(SvgPointerKind.Move, POINTER, PINCH_FAR_LEFT))
        val bothMoved = reducePanZoom(leftMoved, frame, pointer(SvgPointerKind.Move, OTHER_POINTER, PINCH_FAR_RIGHT))
        assertNear(Point(PINCH_FINAL_RATIO, 1f), Point(zoomOf(bothMoved.viewBox), 1f))
        assertNear(docAt(PINCH_MIDPOINT, frame), docAt(PINCH_MIDPOINT, bothMoved.viewBox))
    }

    @Test
    fun zooming_stops_at_the_limits() {
        var state = initialPanZoomState()
        repeat(REPEAT_COUNT) { state = reducePanZoom(state, state.viewBox, wheel(Point(100f, 100f), -WHEEL_MAX_DELTA)) }
        assertNear(Point(PAN_ZOOM_MAX_ZOOM, 1f), Point(zoomOf(state.viewBox), 1f))
        repeat(REPEAT_COUNT) { state = reducePanZoom(state, state.viewBox, wheel(Point(100f, 100f), WHEEL_MAX_DELTA)) }
        assertNear(Point(PAN_ZOOM_MIN_ZOOM, 1f), Point(zoomOf(state.viewBox), 1f))
    }

    @Test
    fun the_grabbed_point_stays_under_the_pointer_when_each_event_is_read_under_the_frame_of_the_last_composition() {
        val frame = fullViewBox()
        val start = Point(100f, 100f)
        val path = listOf(Point(130f, 90f), Point(120f, 140f), Point(60f, 60f))
        var state = reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, start))
        val grabbed = docAt(start, frame)
        var physical = start
        for (next in path) {
            physical = next
            state = reducePanZoom(state, frame, pointer(SvgPointerKind.Move, POINTER, docAt(next, frame)))
        }
        assertNear(grabbed, docAt(physical, state.viewBox))
    }

    @Test
    fun a_released_pointer_no_longer_pans() {
        val frame = fullViewBox()
        val pressed = reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val released = reducePanZoom(pressed, frame, pointer(SvgPointerKind.Up, POINTER, Point(100f, 100f)))
        val stray = reducePanZoom(released, frame, pointer(SvgPointerKind.Move, POINTER, Point(150f, 150f)))
        assertEquals(initialPanZoomState().viewBox, stray.viewBox)
    }

    @Test
    fun a_third_pointer_is_ignored_until_one_lifts() {
        val frame = fullViewBox()
        val two =
            reducePanZoom(
                reducePanZoom(initialPanZoomState(), frame, pointer(SvgPointerKind.Down, POINTER, PINCH_LEFT)),
                frame,
                pointer(SvgPointerKind.Down, OTHER_POINTER, PINCH_RIGHT),
            )
        val three = reducePanZoom(two, frame, pointer(SvgPointerKind.Down, THIRD_POINTER, Point(0f, 0f)))
        assertEquals(setOf(POINTER, OTHER_POINTER), three.pointers.keys)
    }

    @Test
    fun the_demo_writes_the_viewbox_to_the_root_and_keeps_the_scene_nodes() {
        val frame = fullViewBox()
        val initial = initialPanZoomDemoState()
        val pressed = reducePanZoomDemo(initial, frame, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val moved = reducePanZoomDemo(pressed, frame, pointer(SvgPointerKind.Move, POINTER, Point(120f, 100f)))
        assertEquals(moved.pan.viewBox, moved.edited.current.root.viewBox)
        val before = initial.edited.current.root.childNodes
        val after = moved.edited.current.root.childNodes
        assertTrue(before.zip(after).all { pair -> pair.first === pair.second }, "scene children must keep their instances")
    }

    @Test
    fun reset_returns_the_root_to_the_full_document() {
        val frame = fullViewBox()
        val zoomed = reducePanZoomDemo(initialPanZoomDemoState(), frame, wheel(Point(100f, 100f), -WHEEL_MAX_DELTA))
        val reset = resetPanZoomDemo(zoomed)
        assertTrue(zoomOf(zoomed.pan.viewBox) > 1f, "the zoom must have happened before the reset")
        assertEquals(fullViewBox(), reset.edited.current.root.viewBox)
        assertEquals(initialPanZoomState(), reset.pan)
    }

    private fun pointer(
        kind: SvgPointerKind,
        pointerId: Long,
        position: Point,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = kind,
            pointerId = pointerId,
            position = position,
            hit = null,
            scrollDelta = Point(0f, 0f),
            shift = false,
        )

    private fun wheel(
        position: Point,
        deltaY: Float,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = SvgPointerKind.Scroll,
            pointerId = POINTER,
            position = position,
            hit = null,
            scrollDelta = Point(0f, deltaY),
            shift = false,
        )

    /** Test model of the screen: a square viewBox shown over [TEST_SCREEN] pixels. */
    private fun docAt(
        screen: Point,
        view: Rect,
    ): Point = Point(view.x + screen.x * view.width / TEST_SCREEN, view.y + screen.y * view.height / TEST_SCREEN)

    private fun screenAt(
        doc: Point,
        view: Rect,
    ): Point = Point((doc.x - view.x) * TEST_SCREEN / view.width, (doc.y - view.y) * TEST_SCREEN / view.height)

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
        const val OTHER_POINTER: Long = 2L
        const val THIRD_POINTER: Long = 3L
        const val TEST_SCREEN: Float = 200f
        const val TOLERANCE: Float = 1e-3f
        const val WHEEL_DELTA: Float = -100f
        const val WHEEL_MAX_DELTA: Float = 10_000f
        const val REPEAT_COUNT: Int = 20
        val PINCH_LEFT: Point = Point(80f, 100f)
        val PINCH_RIGHT: Point = Point(120f, 100f)
        const val PINCH_FINAL_RATIO: Float = 2f
        val PINCH_FAR_LEFT: Point = Point(60f, 100f)
        val PINCH_FAR_RIGHT: Point = Point(140f, 100f)
        val PINCH_MIDPOINT: Point = Point(100f, 100f)
    }
}
