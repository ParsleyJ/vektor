package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.childNodes
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Unit tests for the pan-and-zoom viewer: pan deltas, wheel zoom about a point, pinch about the
 * midpoint, the zoom limits, and the feedback case where events arrive under a viewBox the viewer has
 * already moved away from before the next composition.
 */
class PanZoomDemoTest {
    @Test
    fun a_drag_pans_the_content_with_the_pointer() {
        val frame = fullViewBox()
        val pressed =
            reducePanZoom(
                state = initialPanZoomState(),
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = POINTER,
                        position = Point(x = 100f, y = 100f),
                        view = frame,
                    ),
            )
        val moved =
            reducePanZoom(
                state = pressed,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 110f, y = 105f),
                        view = frame,
                    ),
            )
        assertEquals(
            expected = Rect(x = -10f, y = -5f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            actual = moved.viewBox,
        )
    }

    @Test
    fun two_moves_read_under_the_same_viewBox_pan_by_the_finger_displacement_once() {
        val frame = fullViewBox()
        val pressed =
            reducePanZoom(
                state = initialPanZoomState(),
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = POINTER,
                        position = Point(x = 100f, y = 100f),
                        view = frame,
                    ),
            )
        val first =
            reducePanZoom(
                state = pressed,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 110f, y = 100f),
                        view = frame,
                    ),
            )
        val second =
            reducePanZoom(
                state = first,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 120f, y = 100f),
                        view = frame,
                    ),
            )
        assertNear(expected = Point(x = -20f, y = 0f), actual = Point(x = second.viewBox.x, y = second.viewBox.y))
    }

    @Test
    fun a_wheel_zoom_keeps_the_document_point_under_the_pointer_stationary() {
        val frame = fullViewBox()
        val panned =
            reducePanZoom(
                state =
                    reducePanZoom(
                        state = initialPanZoomState(),
                        event =
                            pointer(
                                kind = SvgPointerKind.Down,
                                pointerId = POINTER,
                                position = Point(x = 100f, y = 100f),
                                view = frame,
                            ),
                    ),
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 140f, y = 100f),
                        view = frame,
                    ),
            )
        val screen = Point(x = 60f, y = 40f)
        val zoomed =
            reducePanZoom(
                state = panned,
                event = wheel(position = docAt(screen = screen, view = frame), deltaY = WHEEL_DELTA, view = frame),
            )
        assertTrue(
            actual = zoomOf(viewBox = zoomed.viewBox) > zoomOf(viewBox = panned.viewBox),
            message = "scrolling up must zoom in",
        )
        assertNear(
            expected = docAt(screen = screen, view = panned.viewBox),
            actual = docAt(screen = screen, view = zoomed.viewBox),
        )
    }

    @Test
    fun a_pinch_read_under_the_same_viewBox_scales_by_the_finger_distance_ratio() {
        val frame = fullViewBox()
        val down =
            reducePanZoom(
                state = initialPanZoomState(),
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = PINCH_LEFT, view = frame),
            )
        val twoDown =
            reducePanZoom(
                state = down,
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = OTHER_POINTER,
                        position = PINCH_RIGHT,
                        view = frame,
                    ),
            )
        val leftMoved =
            reducePanZoom(
                state = twoDown,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = PINCH_FAR_LEFT,
                        view = frame,
                    ),
            )
        val bothMoved =
            reducePanZoom(
                state = leftMoved,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = OTHER_POINTER,
                        position = PINCH_FAR_RIGHT,
                        view = frame,
                    ),
            )
        assertNear(
            expected = Point(x = PINCH_FINAL_RATIO, y = 1f),
            actual = Point(x = zoomOf(viewBox = bothMoved.viewBox), y = 1f),
        )
        assertNear(
            expected = docAt(screen = PINCH_MIDPOINT, view = frame),
            actual = docAt(screen = PINCH_MIDPOINT, view = bothMoved.viewBox),
        )
    }

    @Test
    fun zooming_stops_at_the_limits() {
        var state = initialPanZoomState()
        repeat(times = REPEAT_COUNT) {
            state =
                reducePanZoom(
                    state = state,
                    event =
                        wheel(
                            position = Point(x = 100f, y = 100f),
                            deltaY = -WHEEL_MAX_DELTA,
                            view = state.viewBox,
                        ),
                )
        }
        assertNear(
            expected = Point(x = PAN_ZOOM_MAX_ZOOM, y = 1f),
            actual = Point(x = zoomOf(viewBox = state.viewBox), y = 1f),
        )
        repeat(times = REPEAT_COUNT) {
            state =
                reducePanZoom(
                    state = state,
                    event = wheel(position = Point(x = 100f, y = 100f), deltaY = WHEEL_MAX_DELTA, view = state.viewBox),
                )
        }
        assertNear(
            expected = Point(x = PAN_ZOOM_MIN_ZOOM, y = 1f),
            actual = Point(x = zoomOf(viewBox = state.viewBox), y = 1f),
        )
    }

    @Test
    fun the_grabbed_point_stays_under_the_pointer_when_each_event_is_read_under_the_viewBox_it_carries() {
        val frame = fullViewBox()
        val start = Point(x = 100f, y = 100f)
        val path = listOf(Point(x = 130f, y = 90f), Point(x = 120f, y = 140f), Point(x = 60f, y = 60f))
        var state =
            reducePanZoom(
                state = initialPanZoomState(),
                event = pointer(kind = SvgPointerKind.Down, pointerId = POINTER, position = start, view = frame),
            )
        val grabbed = docAt(screen = start, view = frame)
        var physical = start
        for (next in path) {
            physical = next
            state =
                reducePanZoom(
                    state = state,
                    event =
                        pointer(
                            kind = SvgPointerKind.Move,
                            pointerId = POINTER,
                            position = docAt(screen = next, view = frame),
                            view = frame,
                        ),
                )
        }
        assertNear(expected = grabbed, actual = docAt(screen = physical, view = state.viewBox))
    }

    @Test
    fun a_released_pointer_no_longer_pans() {
        val frame = fullViewBox()
        val pressed =
            reducePanZoom(
                state = initialPanZoomState(),
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = POINTER,
                        position = Point(x = 100f, y = 100f),
                        view = frame,
                    ),
            )
        val released =
            reducePanZoom(
                state = pressed,
                event =
                    pointer(
                        kind = SvgPointerKind.Up,
                        pointerId = POINTER,
                        position = Point(x = 100f, y = 100f),
                        view = frame,
                    ),
            )
        val stray =
            reducePanZoom(
                state = released,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 150f, y = 150f),
                        view = frame,
                    ),
            )
        assertEquals(expected = initialPanZoomState().viewBox, actual = stray.viewBox)
    }

    @Test
    fun a_third_pointer_is_ignored_until_one_lifts() {
        val frame = fullViewBox()
        val two =
            reducePanZoom(
                state =
                    reducePanZoom(
                        state = initialPanZoomState(),
                        event =
                            pointer(
                                kind = SvgPointerKind.Down,
                                pointerId = POINTER,
                                position = PINCH_LEFT,
                                view = frame,
                            ),
                    ),
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = OTHER_POINTER,
                        position = PINCH_RIGHT,
                        view = frame,
                    ),
            )
        val three =
            reducePanZoom(
                state = two,
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = THIRD_POINTER,
                        position = Point(x = 0f, y = 0f),
                        view = frame,
                    ),
            )
        assertEquals(expected = setOf(POINTER, OTHER_POINTER), actual = three.pointers.keys)
    }

    @Test
    fun the_demo_writes_the_viewbox_to_the_root_and_keeps_the_scene_nodes() {
        val frame = fullViewBox()
        val initial = initialPanZoomDemoState()
        val pressed =
            reducePanZoomDemo(
                state = initial,
                event =
                    pointer(
                        kind = SvgPointerKind.Down,
                        pointerId = POINTER,
                        position = Point(x = 100f, y = 100f),
                        view = frame,
                    ),
            )
        val moved =
            reducePanZoomDemo(
                state = pressed,
                event =
                    pointer(
                        kind = SvgPointerKind.Move,
                        pointerId = POINTER,
                        position = Point(x = 120f, y = 100f),
                        view = frame,
                    ),
            )
        assertEquals(expected = moved.pan.viewBox, actual = moved.edited.current.root.viewBox)
        val before = initial.edited.current.root.childNodes
        val after = moved.edited.current.root.childNodes
        assertTrue(
            actual =
                before.zip(other = after).all { pair ->
                    pair.first === pair.second
                },
            message = "scene children must keep their instances",
        )
    }

    @Test
    fun reset_returns_the_root_to_the_full_document() {
        val frame = fullViewBox()
        val zoomed =
            reducePanZoomDemo(
                state = initialPanZoomDemoState(),
                event = wheel(position = Point(x = 100f, y = 100f), deltaY = -WHEEL_MAX_DELTA, view = frame),
            )
        val reset = resetPanZoomDemo(state = zoomed)
        assertTrue(
            actual = zoomOf(viewBox = zoomed.pan.viewBox) > 1f,
            message = "the zoom must have happened before the reset",
        )
        assertEquals(expected = fullViewBox(), actual = reset.edited.current.root.viewBox)
        assertEquals(expected = initialPanZoomState(), actual = reset.pan)
    }

    private fun pointer(
        kind: SvgPointerKind,
        pointerId: Long,
        position: Point,
        view: Rect,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = kind,
            pointerId = pointerId,
            position = position,
            viewBox = view,
            hit = null,
            scrollDelta = Point(x = 0f, y = 0f),
            shift = false,
        )

    private fun wheel(
        position: Point,
        deltaY: Float,
        view: Rect,
    ): SvgPointerEvent =
        SvgPointerEvent(
            kind = SvgPointerKind.Scroll,
            pointerId = POINTER,
            position = position,
            viewBox = view,
            hit = null,
            scrollDelta = Point(x = 0f, y = deltaY),
            shift = false,
        )

    /** Test model of the screen: a square viewBox shown over [TEST_SCREEN] pixels. */
    private fun docAt(
        screen: Point,
        view: Rect,
    ): Point =
        Point(x = view.x + screen.x * view.width / TEST_SCREEN, y = view.y + screen.y * view.height / TEST_SCREEN)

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
        const val OTHER_POINTER: Long = 2L
        const val THIRD_POINTER: Long = 3L
        const val TEST_SCREEN: Float = 200f
        const val TOLERANCE: Float = 1e-3f
        const val WHEEL_DELTA: Float = -100f
        const val WHEEL_MAX_DELTA: Float = 10_000f
        const val REPEAT_COUNT: Int = 20
        const val PINCH_FINAL_RATIO: Float = 2f
        val PINCH_LEFT: Point = Point(x = 80f, y = 100f)
        val PINCH_RIGHT: Point = Point(x = 120f, y = 100f)
        val PINCH_FAR_LEFT: Point = Point(x = 60f, y = 100f)
        val PINCH_FAR_RIGHT: Point = Point(x = 140f, y = 100f)
        val PINCH_MIDPOINT: Point = Point(x = 100f, y = 100f)
    }
}
