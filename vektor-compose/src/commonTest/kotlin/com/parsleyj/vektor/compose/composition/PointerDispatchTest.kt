package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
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

    private fun oneRectDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f)
            }
        }
}
