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
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput {
                down(Offset(width * 0.4f, height * 0.5f))
                moveTo(Offset(width * 0.9f, height * 0.9f))
                up()
            }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            val hit = down.hit.let(::assertNotNull)
            assertTrue(abs(down.position.x - 40f) < 1f && abs(down.position.y - 50f) < 1f, "down at ${down.position}")
            val moves = events.filter { it.kind == SvgPointerKind.Move }
            assertTrue(moves.isNotEmpty(), "a drag must report moves; got $events")
            moves.forEach { assertEquals(hit, it.hit, "a captured drag keeps its node: $it") }
            assertEquals(SvgPointerKind.Up, events.last().kind)
            assertEquals(hit, events.last().hit)
        }

    // A press over empty space hits nothing, so the Down carries a null hit.
    @Test
    fun `a press over empty space reports no hit`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput {
                click(Offset(width * 0.9f, height * 0.9f))
            }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            assertNull(down.hit, "an empty-space press must report no hit: $down")
        }

    // A callback swapped to null mid-life removes the pointer input: later gestures report nothing.
    @Test
    fun `swapping the callback to null stops all pointer events`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            var callback by mutableStateOf<((SvgPointerEvent) -> Unit)?>({ events += it })
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = callback,
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(Offset(width * 0.4f, height * 0.5f)) }
            waitForIdle()
            val delivered = events.size
            assertTrue(delivered > 0, "the callback must receive events before the swap")

            runOnIdle { callback = null }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(Offset(width * 0.4f, height * 0.5f)) }
            waitForIdle()
            assertEquals(delivered, events.size, "a null callback must receive nothing")
        }

    // The callback is read live: a swapped non-null callback gets every later event, the old one none.
    @Test
    fun `a swapped callback receives the later events and the old one receives none`() =
        runComposeUiTest {
            val first = mutableListOf<SvgPointerEvent>()
            val second = mutableListOf<SvgPointerEvent>()
            var callback by mutableStateOf<((SvgPointerEvent) -> Unit)?>({ first += it })
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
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
            onNodeWithTag("canvas").performTouchInput { click(Offset(width * 0.4f, height * 0.5f)) }
            waitForIdle()
            assertTrue(first.isEmpty(), "the replaced callback must receive nothing; got $first")
            assertTrue(second.isNotEmpty(), "the swapped-in callback must receive the events")
        }

    // Two pointers pressed at once each keep the node they went down on, independently.
    @Test
    fun `two simultaneous pointers each keep the node they went down on`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        rect(x = 0f, y = 0f, width = 20f, height = 20f)
                        rect(x = 60f, y = 60f, width = 20f, height = 20f)
                    }
                }
            val leftNode = doc.root.children[0].nodeId
            val rightNode = doc.root.children[1].nodeId
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = doc,
                        modifier = Modifier.fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput {
                down(1, Offset(width * 0.1f, height * 0.1f))
                down(2, Offset(width * 0.7f, height * 0.7f))
                moveTo(1, Offset(width * 0.9f, height * 0.9f))
                moveTo(2, Offset(width * 0.5f, height * 0.5f))
                up(1)
                up(2)
            }
            waitForIdle()

            // Android numbers the pointers itself.
            val pointerIds = events.filter { it.kind == SvgPointerKind.Down }.map { it.pointerId }
            val firstMoves = events.filter { it.pointerId == pointerIds[0] && it.kind == SvgPointerKind.Move }
            val secondMoves = events.filter { it.pointerId == pointerIds[1] && it.kind == SvgPointerKind.Move }
            assertTrue(firstMoves.isNotEmpty() && secondMoves.isNotEmpty(), "both pointers must move; got $events")
            firstMoves.forEach { assertEquals(leftNode, it.hit, "pointer 1 keeps its node: $it") }
            secondMoves.forEach { assertEquals(rightNode, it.hit, "pointer 2 keeps its node: $it") }
        }

    // Pins the padding claim (ADR-0033): the pointer input sits after the caller's padding, so a tap at the
    // outer (10dp, 10dp) corner is the canvas origin and reports document (0, 0), not an offset by padding.
    @Test
    fun `padding on the caller modifier does not shift the document position`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneRectDoc(),
                        modifier = Modifier.padding(10.dp).fillMaxSize(),
                        onPointerEvent = { events += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput { click(Offset(width * 0.1f, height * 0.1f)) }
            waitForIdle()
            val down = events.first { it.kind == SvgPointerKind.Down }
            assertTrue(abs(down.position.x) < 1f && abs(down.position.y) < 1f, "position was ${down.position}")
        }

    // A drag that starts over empty space hits nothing, so the canvas consumes nothing and the draggable
    // parent still receives the drag.
    @Test
    fun `a drag over empty space still reaches a draggable parent`() =
        runComposeUiTest {
            var dragged = 0f
            setContent {
                Box(
                    Modifier
                        .size(100.dp)
                        .testTag("canvas")
                        .draggable(
                            state = rememberDraggableState { delta -> dragged += delta },
                            orientation = Orientation.Horizontal,
                        ),
                ) {
                    Vektor(document = oneRectDoc(), modifier = Modifier.fillMaxSize(), onPointerEvent = { })
                }
            }
            waitForIdle()
            onNodeWithTag("canvas").performTouchInput {
                down(Offset(width * 0.9f, height * 0.9f))
                moveBy(Offset(-width * 0.5f, 0f))
                up()
            }
            waitForIdle()
            assertTrue(dragged < 0f, "the parent must still receive a drag over empty space; got $dragged")
        }

    // The same for a wheel scroll over empty space: the scrollable parent still receives it.
    @Test
    fun `a scroll over empty space still reaches a scrollable parent`() =
        runComposeUiTest {
            var scrolled = 0f
            setContent {
                Box(
                    Modifier
                        .size(100.dp)
                        .testTag("canvas")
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
            onNodeWithTag("canvas").performMouseInput {
                moveTo(Offset(width * 0.9f, height * 0.9f))
                scroll(SCROLL_STEPS)
            }
            // On single-threaded web targets the synchronous waitForIdle() never yields to the event
            // loop, so a pending wheel scroll cannot settle and it times out; awaitIdle() suspends instead.
            awaitIdle()
            assertTrue(scrolled != 0f, "the parent must still receive a scroll over empty space; got $scrolled")
        }

    // The document swaps to a new viewBox and a press follows at once. Whether or not the prepared tree
    // has caught up, the event's viewBox is the one its position was mapped through: a 40% press lands
    // at 40% of that viewBox.
    @Test
    fun `an event carries the viewBox its position was mapped through after the document changes`() =
        runComposeUiTest {
            val events = mutableListOf<SvgPointerEvent>()
            var document by mutableStateOf(oneRectDoc())
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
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
            onNodeWithTag("canvas").performTouchInput { click(Offset(width * 0.4f, height * 0.5f)) }
            waitForIdle()

            val down = events.first { it.kind == SvgPointerKind.Down }
            val view = down.viewBox
            assertEquals(Rect(0f, 0f, 50f, 50f), view, "the press must be mapped through the new viewBox")
            assertTrue(abs(down.position.x - (view.x + 0.4f * view.width)) < 0.5f, "x of ${down.position} in $view")
            assertTrue(abs(down.position.y - (view.y + 0.5f * view.height)) < 0.5f, "y of ${down.position} in $view")
        }

    private fun oneRectDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f)
            }
        }

    private fun zoomedDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 50f, 50f)) {
                rect(x = 10f, y = 15f, width = 20f, height = 20f)
            }
        }
}
