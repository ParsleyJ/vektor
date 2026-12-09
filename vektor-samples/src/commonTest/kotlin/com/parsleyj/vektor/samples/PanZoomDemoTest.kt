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
        val pressed = reducePanZoom(initialPanZoomState(), pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val moved = reducePanZoom(pressed, pointer(SvgPointerKind.Move, POINTER, Point(110f, 105f)))
        assertEquals(Rect(-10f, -5f, REACTIVE_VIEWBOX_SIZE, REACTIVE_VIEWBOX_SIZE), moved.viewBox)
    }

    @Test
    fun a_wheel_zoom_keeps_the_document_point_under_the_pointer_stationary() {
        val before = initialPanZoomState()
        val pivot = Point(60f, 40f)
        val screen = screenAt(pivot, before.viewBox)
        val zoomed = reducePanZoom(before, wheel(pivot, WHEEL_DELTA))
        assertTrue(zoomOf(zoomed.viewBox) > 1f, "scrolling up must zoom in")
        assertNear(pivot, docAt(screen, zoomed.viewBox))
    }

    @Test
    fun a_pinch_scales_by_the_distance_ratio_and_keeps_the_midpoint_under_the_fingers() {
        val down = reducePanZoom(initialPanZoomState(), pointer(SvgPointerKind.Down, POINTER, PINCH_LEFT))
        val twoDown = reducePanZoom(down, pointer(SvgPointerKind.Down, OTHER_POINTER, PINCH_RIGHT))
        val squeezed = reducePanZoom(twoDown, pointer(SvgPointerKind.Move, POINTER, PINCH_LEFT_CLOSER))
        assertNear(Point(PINCH_RATIO, 1f), Point(zoomOf(squeezed.viewBox), 1f))
        val midpointDoc = Point(100f, 100f)
        assertNear(Point(90f, 100f), screenAt(midpointDoc, squeezed.viewBox))
    }

    @Test
    fun zooming_stops_at_the_limits() {
        var state = initialPanZoomState()
        repeat(REPEAT_COUNT) { state = reducePanZoom(state, wheel(Point(100f, 100f), -WHEEL_MAX_DELTA)) }
        assertNear(Point(PAN_ZOOM_MAX_ZOOM, 1f), Point(zoomOf(state.viewBox), 1f))
        repeat(REPEAT_COUNT) { state = reducePanZoom(state, wheel(Point(100f, 100f), WHEEL_MAX_DELTA)) }
        assertNear(Point(PAN_ZOOM_MIN_ZOOM, 1f), Point(zoomOf(state.viewBox), 1f))
    }

    @Test
    fun the_grabbed_point_stays_under_the_pointer_when_each_event_is_read_under_the_moved_view() {
        val start = Point(100f, 100f)
        val path = listOf(Point(130f, 90f), Point(120f, 140f), Point(60f, 60f))
        var state = reducePanZoom(initialPanZoomState(), pointer(SvgPointerKind.Down, POINTER, start))
        val grabbed = docAt(start, initialPanZoomState().viewBox)
        var physical = start
        for (next in path) {
            val position = docAt(next, state.viewBox)
            physical = next
            state = reducePanZoom(state, pointer(SvgPointerKind.Move, POINTER, position))
        }
        assertNear(grabbed, docAt(physical, state.viewBox))
    }

    @Test
    fun a_released_pointer_no_longer_pans() {
        val pressed = reducePanZoom(initialPanZoomState(), pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val released = reducePanZoom(pressed, pointer(SvgPointerKind.Up, POINTER, Point(100f, 100f)))
        val stray = reducePanZoom(released, pointer(SvgPointerKind.Move, POINTER, Point(150f, 150f)))
        assertEquals(initialPanZoomState().viewBox, stray.viewBox)
    }

    @Test
    fun a_third_pointer_is_ignored_until_one_lifts() {
        val two =
            reducePanZoom(
                reducePanZoom(initialPanZoomState(), pointer(SvgPointerKind.Down, POINTER, PINCH_LEFT)),
                pointer(SvgPointerKind.Down, OTHER_POINTER, PINCH_RIGHT),
            )
        val three = reducePanZoom(two, pointer(SvgPointerKind.Down, THIRD_POINTER, Point(0f, 0f)))
        assertEquals(setOf(POINTER, OTHER_POINTER), three.pointers.keys)
    }

    @Test
    fun the_demo_writes_the_viewbox_to_the_root_and_keeps_the_scene_nodes() {
        val initial = initialPanZoomDemoState()
        val pressed = reducePanZoomDemo(initial, pointer(SvgPointerKind.Down, POINTER, Point(100f, 100f)))
        val moved = reducePanZoomDemo(pressed, pointer(SvgPointerKind.Move, POINTER, Point(120f, 100f)))
        assertEquals(moved.pan.viewBox, moved.edited.current.root.viewBox)
        val before = initial.edited.current.root.childNodes
        val after = moved.edited.current.root.childNodes
        assertTrue(before.zip(after).all { pair -> pair.first === pair.second }, "scene children must keep their instances")
    }

    @Test
    fun reset_returns_the_root_to_the_full_document() {
        val zoomed = reducePanZoomDemo(initialPanZoomDemoState(), wheel(Point(100f, 100f), -WHEEL_MAX_DELTA))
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
        const val PINCH_RATIO: Float = 1.5f
        val PINCH_LEFT: Point = Point(80f, 100f)
        val PINCH_RIGHT: Point = Point(120f, 100f)
        val PINCH_LEFT_CLOSER: Point = Point(60f, 100f)
    }
}
