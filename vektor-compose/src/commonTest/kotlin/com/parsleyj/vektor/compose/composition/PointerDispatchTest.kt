package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/** Wheel steps sent in the scroll test: enough for a scrollable to move. */
private const val SCROLL_STEPS: Float = 3f

/**
 * End-to-end pointer dispatch (ADR-0033) through a mounted [Vektor]. The viewBox is 100x100 over a
 * 100.dp canvas, so a fraction of the canvas tag lands at that same fraction of document space in any
 * density. The rect covers (20,30)-(60,70).
 */
@OptIn(ExperimentalTestApi::class)
class PointerDispatchTest {
    // A press inside the rect and a drag out of it: every Move and the Up keep reporting the node the
    // press landed on, and the Down reports that node at the document position of the press.
    @Test
    fun `a drag keeps the node it went down on after the pointer leaves it`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                down(position = Offset(x = width * 0.4f, y = height * 0.5f))
                moveTo(position = Offset(x = width * 0.9f, y = height * 0.9f))
                up()
            }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            val hit = down.hit.let(block = ::assertNotNull)
            assertTrue(
                actual = abs(x = down.position.x - 40f) < 1f && abs(x = down.position.y - 50f) < 1f,
                message = "down at ${down.position}",
            )
            val moves = events.filter { it.kind == SvgPointerKind.Move }
            assertTrue(actual = moves.isNotEmpty(), message = "a drag must report moves; got $events")
            moves.forEach {
                assertEquals(
                    expected = hit,
                    actual = it.hit,
                    message = "a captured drag keeps its node: $it",
                )
            }
            assertEquals(expected = SvgPointerKind.Up, actual = events.last().kind)
            assertEquals(expected = hit, actual = events.last().hit)
        }

    // A press over empty space hits nothing, so the Down carries a null hit.
    @Test
    fun `a press over empty space reports no hit`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(position = Offset(x = width * 0.9f, y = height * 0.9f))
            }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            assertNull(actual = down.hit, message = "an empty-space press must report no hit: $down")
        }

    // A callback swapped to null mid-life removes the pointer input: later gestures report nothing.
    @Test
    fun `swapping the callback to null stops all pointer events`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            var callback by mutableStateOf<((SvgPointerEvent) -> Unit)?>(value = { events += it })
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = callback,
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(
                    position =
                        Offset(
                            x = width * 0.4f,
                            y =
                                height * 0.5f,
                        ),
                )
            }
            waitForIdle()
            val delivered = events.size
            assertTrue(actual = delivered > 0, message = "the callback must receive events before the swap")

            runOnIdle { callback = null }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(
                    position =
                        Offset(
                            x = width * 0.4f,
                            y =
                                height * 0.5f,
                        ),
                )
            }
            waitForIdle()
            assertEquals(expected = delivered, actual = events.size, message = "a null callback must receive nothing")
        }

    // The callback is read live: a swapped non-null callback gets every later event, the old one none.
    @Test
    fun `a swapped callback receives the later events and the old one receives none`() =
        runComposeUiTest {
            val first = mutableListOf<SvgPointerEvent>()
            val second = mutableListOf<SvgPointerEvent>()
            var callback by mutableStateOf<((SvgPointerEvent) -> Unit)?>(value = { first += it })
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = callback,
                    )
                }
            }
            waitForIdle()
            runOnIdle { callback = { second += it } }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(
                    position =
                        Offset(
                            x = width * 0.4f,
                            y =
                                height * 0.5f,
                        ),
                )
            }
            waitForIdle()
            assertTrue(actual = first.isEmpty(), message = "the replaced callback must receive nothing; got $first")
            assertTrue(actual = second.isNotEmpty(), message = "the swapped-in callback must receive the events")
        }

    // Two pointers pressed at once each keep the node they went down on, independently.
    @Test
    fun `two simultaneous pointers each keep the node they went down on`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            val doc =
                Build.document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                        rect(x = 0f, y = 0f, width = 20f, height = 20f)
                        rect(x = 60f, y = 60f, width = 20f, height = 20f)
                    }
                }
            val leftNode = doc.root.children[0].nodeId
            val rightNode = doc.root.children[1].nodeId
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = doc,
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                down(pointerId = 1, position = Offset(x = width * 0.1f, y = height * 0.1f))
                down(pointerId = 2, position = Offset(x = width * 0.7f, y = height * 0.7f))
                moveTo(pointerId = 1, position = Offset(x = width * 0.9f, y = height * 0.9f))
                moveTo(pointerId = 2, position = Offset(x = width * 0.5f, y = height * 0.5f))
                up(pointerId = 1)
                up(pointerId = 2)
            }
            waitForIdle()

            // Android numbers the pointers itself.
            val pointerIds = events.filter { it.kind == SvgPointerKind.Down }.map { it.pointerId }
            val firstMoves = events.filter { it.pointerId == pointerIds[0] && it.kind == SvgPointerKind.Move }
            val secondMoves = events.filter { it.pointerId == pointerIds[1] && it.kind == SvgPointerKind.Move }
            assertTrue(
                actual = firstMoves.isNotEmpty() && secondMoves.isNotEmpty(),
                message = "both pointers must move; got $events",
            )
            firstMoves.forEach {
                assertEquals(
                    expected = leftNode,
                    actual = it.hit,
                    message = "pointer 1 keeps its node: $it",
                )
            }
            secondMoves.forEach {
                assertEquals(
                    expected = rightNode,
                    actual = it.hit,
                    message = "pointer 2 keeps its node: $it",
                )
            }
        }

    // Pins the padding claim (ADR-0033): the pointer input sits after the caller's padding, so a tap at the
    // outer (10dp, 10dp) corner is the canvas origin and reports document (0, 0), not an offset by padding.
    @Test
    fun `padding on the caller modifier does not shift the document position`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.padding(all = 10.dp).fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(
                    position =
                        Offset(
                            x = width * 0.1f,
                            y =
                                height * 0.1f,
                        ),
                )
            }
            waitForIdle()
            val down = events.first { it.kind == SvgPointerKind.Down }
            assertTrue(
                actual = abs(x = down.position.x) < 1f && abs(x = down.position.y) < 1f,
                message = "position was ${down.position}",
            )
        }

    // A drag that starts over empty space hits nothing, so the canvas consumes nothing and the draggable
    // parent still receives the drag.
    @Test
    fun `a drag over empty space still reaches a draggable parent`() =
        runComposeUiTest {
            var dragged = 0f
            setContent {
                Box(
                    modifier =
                        Modifier
                            .size(size = 100.dp)
                            .testTag(tag = "canvas")
                            .draggable(
                                state = rememberDraggableState { delta -> dragged += delta },
                                orientation = Orientation.Horizontal,
                            ),
                ) {
                    Vektor(document = oneRectDoc(), modifier = Modifier.fillMaxSize(), onPointerEvent = { })
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                down(position = Offset(x = width * 0.9f, y = height * 0.9f))
                moveBy(delta = Offset(x = -width * 0.5f, y = 0f))
                up()
            }
            waitForIdle()
            assertTrue(
                actual = dragged < 0f,
                message = "the parent must still receive a drag over empty space; got $dragged",
            )
        }

    // The same for a wheel scroll over empty space: the scrollable parent still receives it.
    @Test
    fun `a scroll over empty space still reaches a scrollable parent`() =
        runComposeUiTest {
            var scrolled = 0f
            setContent {
                Box(
                    modifier =
                        Modifier
                            .size(size = 100.dp)
                            .testTag(tag = "canvas")
                            .scrollable(
                                state =
                                    rememberScrollableState { delta ->
                                        scrolled += delta
                                        delta
                                    },
                                orientation = Orientation.Vertical,
                            ),
                ) {
                    Vektor(document = oneRectDoc(), modifier = Modifier.fillMaxSize(), onPointerEvent = { })
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performMouseInput {
                moveTo(position = Offset(x = width * 0.9f, y = height * 0.9f))
                scroll(delta = SCROLL_STEPS)
            }
            // On single-threaded web targets the synchronous waitForIdle() never yields to the event
            // loop, so a pending wheel scroll cannot settle and it times out; awaitIdle() suspends instead.
            awaitIdle()
            assertTrue(
                actual = scrolled != 0f,
                message = "the parent must still receive a scroll over empty space; got $scrolled",
            )
        }

    // The document swaps to a new viewBox and a press follows at once. Whether or not the prepared tree
    // has caught up, the event's viewBox is the one its position was mapped through: a 40% press lands
    // at 40% of that viewBox.
    @Test
    fun `an event carries the viewBox its position was mapped through after the document changes`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            var document by mutableStateOf(value = oneRectDoc())
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = document,
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            runOnIdle { document = zoomedDoc() }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(
                    position =
                        Offset(
                            x = width * 0.4f,
                            y =
                                height * 0.5f,
                        ),
                )
            }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            val view = down.viewBox
            assertEquals(
                expected = Rect(x = 0f, y = 0f, width = 50f, height = 50f),
                actual = view,
                message = "the press must be mapped through the new viewBox",
            )
            assertTrue(
                actual = abs(x = down.position.x - (view.x + 0.4f * view.width)) < 0.5f,
                message = "x of ${down.position} in $view",
            )
            assertTrue(
                actual = abs(x = down.position.y - (view.y + 0.5f * view.height)) < 0.5f,
                message = "y of ${down.position} in $view",
            )
        }

    private fun oneRectDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f)
            }
        }

    private fun zoomedDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 50f, height = 50f)) {
                rect(x = 10f, y = 15f, width = 20f, height = 20f)
            }
        }
}
