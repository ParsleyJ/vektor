package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.InputTargetTap
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pointer input over slots: template elements never capture it, input targets take it on their
 * shape, slots stack in paint order with fallthrough, gestures continue outside the slot, and
 * host gestures coexist with slot gestures.
 *
 * Every document has a 100×100 viewBox over a 100.dp canvas, so touch positions are given in
 * viewBox units through [at].
 */
@OptIn(ExperimentalTestApi::class)
class SlotInputTest {
    /** R21, AC1 input: a decorative ring painted over the photo slot does not block its taps. */
    @Test
    fun decor_above_does_not_block() =
        runComposeUiTest {
            var photoTaps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = FRAME_OVER_PHOTO, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "photo", placement = SlotPlacement.Element("photo")) {
                            Box(Modifier.fillMaxSize().clickable { photoTaps++ })
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(at(50f, 25f)) }
            waitForIdle()
            assertEquals(1, photoTaps, "a tap on the ring over the photo reaches the photo's clickable")
        }

    /**
     * R22: a tap on an input target's shape reports its id and template position and does not
     * reach the slot below; a tap inside its bounding box but off its shape reaches the slot.
     */
    @Test
    fun input_target_reports_id_and_blocks_below() =
        runComposeUiTest {
            var photoTaps = 0
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        svg = PLACEHOLDER_OVER_PHOTO,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf("ph"),
                        onInputTarget = { tap -> targetTaps += tap },
                    ) {
                        Slot(key = "photo", placement = SlotPlacement.Element("photo")) {
                            Box(Modifier.fillMaxSize().clickable { photoTaps++ })
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(at(50f, 50f)) }
            waitForIdle()
            val tap = targetTaps.single()
            assertEquals("ph", tap.id)
            assertEquals(50f, tap.position.x, 1f, "tap x in template units")
            assertEquals(50f, tap.position.y, 1f, "tap y in template units")
            assertEquals(0, photoTaps, "the target consumes the tap, so the slot below gets none")

            onNodeWithTag("canvas").performTouchInput { click(at(32f, 32f)) }
            waitForIdle()
            assertEquals(1, targetTaps.size, "a tap off the circle, inside its bounding box, is not the target's")
            assertEquals(1, photoTaps, "a tap off the target's shape reaches the slot below")
        }

    /** The tap area of a marked shape includes what its markers draw, and nothing between them. */
    @Test
    fun a_tap_on_a_marker_reaches_the_marked_shape() =
        runComposeUiTest {
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        svg = LINE_WITH_MARKER,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf("line"),
                        onInputTarget = { tap -> targetTaps += tap },
                    ) {}
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(at(80f, 35f)) }
            waitForIdle()
            assertEquals(listOf("line"), targetTaps.map { tap -> tap.id }, "a tap on the marker, off the line")

            onNodeWithTag("canvas").performTouchInput { click(at(40f, 35f)) }
            waitForIdle()
            assertEquals(1, targetTaps.size, "a tap inside the common box, off the line and off the marker")
        }

    /**
     * R23: a drag that leaves the slot keeps delivering deltas to it; double tap, long press and
     * a pinch that spreads past the slot reach the slots' standard detectors.
     */
    @Test
    fun drag_continues_outside_slot() =
        runComposeUiTest {
            var farthestDragWidths = 0f
            var doubleTaps = 0
            var longPresses = 0
            var zoom = 1f
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = THREE_SMALL_BOXES, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "drag", placement = SlotPlacement.Element("drag")) {
                            Box(
                                Modifier.fillMaxSize().pointerInput(Unit) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        farthestDragWidths = maxOf(farthestDragWidths, change.position.x / size.width)
                                    }
                                },
                            )
                        }
                        Slot(key = "tap", placement = SlotPlacement.Element("tap")) {
                            Box(
                                Modifier.fillMaxSize().pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = { doubleTaps++ }, onLongPress = { longPresses++ })
                                },
                            )
                        }
                        Slot(key = "pinch", placement = SlotPlacement.Element("pinch")) {
                            Box(
                                Modifier.fillMaxSize().pointerInput(Unit) {
                                    detectTransformGestures { _, _, gestureZoom, _ -> zoom *= gestureZoom }
                                },
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            // The drag slot spans x 10..20: x = 50 is 4 box widths from its left edge.
            canvas.performTouchInput {
                down(at(15f, 15f))
                moveTo(at(30f, 15f))
                moveTo(at(50f, 15f))
                up()
            }
            canvas.performTouchInput { doubleClick(at(15f, 50f)) }
            canvas.performTouchInput { longClick(at(15f, 50f)) }
            canvas.performTouchInput { pinch(at(14f, 85f), at(0f, 85f), at(16f, 85f), at(60f, 85f)) }
            waitForIdle()
            assertTrue(
                farthestDragWidths >= 3f,
                "the drag keeps delivering moves 3 box widths outside the slot; got $farthestDragWidths widths",
            )
            assertEquals(1, doubleTaps, "double tap")
            assertEquals(1, longPresses, "long press")
            assertTrue(zoom > 1f, "the pinch zooms; got $zoom")
        }

    /**
     * R24, AC9: the upper of two overlapping slots gets the tap; when it only observes, the tap
     * falls through to the slot below; a tap in the upper slot's clipped-away corner falls
     * through as well.
     */
    @Test
    fun top_first_then_fallthrough() =
        runComposeUiTest {
            var topConsumes by mutableStateOf(value = true)
            var topTaps = 0
            var topObserved = 0
            var bottomTaps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = OVERLAPPING_SLOTS, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "bottom", placement = SlotPlacement.Element("bottom")) {
                            Box(Modifier.fillMaxSize().clickable { bottomTaps++ })
                        }
                        Slot(key = "top", placement = SlotPlacement.Element("top")) {
                            val content =
                                if (topConsumes) {
                                    Modifier.clickable { topTaps++ }
                                } else {
                                    Modifier.pointerInput(Unit) { observeDowns { topObserved++ } }
                                }
                            Box(Modifier.fillMaxSize().then(content))
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput { click(at(55f, 55f)) }
            waitForIdle()
            assertEquals(1, topTaps, "the upper slot gets the tap")
            assertEquals(0, bottomTaps, "the upper slot consumed it")

            canvas.performTouchInput { click(at(33f, 33f)) }
            waitForIdle()
            assertEquals(1, topTaps, "the upper slot's clipped-away corner is not its own")
            assertEquals(1, bottomTaps, "a tap in the clipped-away corner falls through")

            topConsumes = false
            waitForIdle()
            canvas.performTouchInput { click(at(55f, 55f)) }
            waitForIdle()
            assertTrue(topObserved > 0, "the observing upper slot sees the tap")
            assertEquals(2, bottomTaps, "an unconsumed tap falls through to the slot below")
        }

    /**
     * R25: with a host `transformable` around `Vektor`, a one-finger drag on a slot moves the
     * slot and the host sees it consumed; a two-finger pinch over the slot zooms the host.
     */
    @Test
    fun template_pinch_and_slot_drag_coexist() =
        runComposeUiTest {
            var slotDragX = 0f
            var hostZoom = 1f
            var hostPan = Offset.Zero
            setContent {
                val hostState =
                    rememberTransformableState { zoomChange, panChange, _ ->
                        hostZoom *= zoomChange
                        hostPan += panChange
                    }
                Box(Modifier.size(100.dp).testTag("canvas").transformable(hostState)) {
                    Vektor(svg = PHOTO_ONLY, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "photo", placement = SlotPlacement.Element("photo")) {
                            Box(Modifier.fillMaxSize().pointerInput(Unit) { dragWithOneFinger { dx -> slotDragX += dx } })
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput {
                down(at(40f, 50f))
                moveTo(at(50f, 50f))
                moveTo(at(60f, 50f))
                up()
            }
            waitForIdle()
            assertTrue(slotDragX > 0f, "the one-finger drag moves the slot; got $slotDragX")
            assertEquals(Offset.Zero, hostPan, "the host sees the slot's drag consumed")
            assertEquals(1f, hostZoom, "a one-finger drag does not zoom")

            canvas.performTouchInput { pinch(at(45f, 50f), at(25f, 50f), at(55f, 50f), at(75f, 50f)) }
            waitForIdle()
            assertTrue(hostZoom > 1f, "the pinch over the slot zooms the host; got $hostZoom")
        }
}

/** A point in viewBox units on the 100×100-viewBox test canvas. */
private fun TouchInjectionScope.at(
    x: Float,
    y: Float,
): Offset = Offset(width * x / 100f, height * y / 100f)

/** Calls [onDown] for every down, consuming nothing. */
private suspend fun PointerInputScope.observeDowns(onDown: () -> Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        onDown()
    }
}

/**
 * Consumes the moves of a one-finger drag and reports their x deltas; a second finger ends
 * the drag unconsumed, so an enclosing pinch takes over.
 */
private suspend fun PointerInputScope.dragWithOneFinger(onDragX: (Float) -> Unit) {
    awaitEachGesture {
        awaitFirstDown()
        var dragging = true
        while (dragging) {
            val event = awaitPointerEvent()
            val change = event.changes.singleOrNull()
            if (change == null || !change.pressed) {
                dragging = false
            } else {
                onDragX(change.positionChange().x)
                change.consume()
            }
        }
    }
}

/** A photo rect with a stroked ring painted over it. */
private const val FRAME_OVER_PHOTO: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="photo" x="20" y="20" width="60" height="60" fill="#888888"/>
  <circle cx="50" cy="50" r="25" fill="none" stroke="#000000" stroke-width="10"/>
</svg>"""

/** A photo rect with a circular placeholder (r = 20) painted over its centre. */
private const val PLACEHOLDER_OVER_PHOTO: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="photo" x="10" y="10" width="80" height="80" fill="#888888"/>
  <circle id="ph" cx="50" cy="50" r="20" fill="#ff0000"/>
</svg>"""

/** A line from (20, 50) to (80, 50) with a 40 by 40 square marker centred on its end. */
private const val LINE_WITH_MARKER: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <marker id="m" markerUnits="userSpaceOnUse" markerWidth="40" markerHeight="40" refX="20" refY="20">
    <rect width="40" height="40" fill="#ff0000"/>
  </marker>
  <path id="line" d="M20 50H80" stroke="#000000" stroke-width="4" marker-end="url(#m)"/>
</svg>"""

/** Three 10×10 boxes: `drag` and `tap` at the left, `pinch` at the bottom left. */
private const val THREE_SMALL_BOXES: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="drag" x="10" y="10" width="10" height="10" fill="#888888"/>
  <rect id="tap" x="10" y="45" width="10" height="10" fill="#888888"/>
  <rect id="pinch" x="10" y="80" width="10" height="10" fill="#888888"/>
</svg>"""

/** Two overlapping rects; the upper one is clipped by a circle that cuts its top-left corner. */
private const val OVERLAPPING_SLOTS: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="round"><circle cx="60" cy="60" r="30"/></clipPath>
  <rect id="bottom" x="10" y="10" width="60" height="60" fill="#888888"/>
  <g clip-path="url(#round)">
    <rect id="top" x="30" y="30" width="60" height="60" fill="#444444"/>
  </g>
</svg>"""

/** One photo rect. */
private const val PHOTO_ONLY: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="photo" x="20" y="20" width="60" height="60" fill="#888888"/>
</svg>"""
