package com.parsleyj.vektor.compose.composition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.internal.inbound.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.VektorInstrumentation
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Slot changes stay off the template path and recompose only the slot that changed. */
@OptIn(ExperimentalTestApi::class)
class SlotRecompositionTest {
    /**
     * 60 frames of animated slot content, then 60 frames of a moving slot, draw the
     * template 0 times and run no projection and no splice. The slot pixels still follow both
     * changes, captures included, so on this platform a layer's content and property changes
     * refresh without a parent redraw.
     */
    @Test
    fun content_and_geometry_change_do_not_redraw_template() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var x by mutableFloatStateOf(value = MOVE_START)
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(value = LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(svg = BASE) {
                        Slot(key = "blink", placement = SlotPlacement.Above(id = "base"), geometry = {
                            SlotGeometry(box = Rect(x = 10f, y = 10f, width = 30f, height = 30f))
                        }) { Blinker() }
                        Slot(key = "move", placement = SlotPlacement.Above(id = "base"), geometry = {
                            SlotGeometry(box = Rect(x = x, y = 60f, width = 30f, height = 30f))
                        }) { Fill(color = SlotBlue) }
                    }
                }
            }
            repeat(times = WARMUP_FRAMES) { mainClock.advanceTimeByFrame() }
            val draws = instrumentation.templateDraws
            val projections = instrumentation.projections
            val splices = instrumentation.splices
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 20f,
                y = 75f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "moving slot at its start",
            )

            repeat(times = FRAMES) { mainClock.advanceTimeByFrame() }
            val blink = pixels(tag = "c").at(x = 25f, y = 25f)
            mainClock.advanceTimeByFrame()
            assertNotEquals(
                illegal = blink,
                actual = pixels(tag = "c").at(x = 25f, y = 25f),
                message = "the animated content refreshed",
            )
            repeat(times = FRAMES) { frame ->
                x = MOVE_START + frame * MOVE_STEP
                mainClock.advanceTimeByFrame()
            }
            val after = pixels(tag = "c")
            after.assertColorAt(
                x = 20f,
                y = 75f,
                expected = Color.Green,
                tolerance = TOLERANCE,
                what = "moving slot left its start",
            )
            after.assertColorAt(
                x = 65f,
                y = 75f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "moving slot at its end",
            )

            assertEquals(expected = draws, actual = instrumentation.templateDraws, message = "template draws")
            assertEquals(expected = projections, actual = instrumentation.projections, message = "projections")
            assertEquals(expected = splices, actual = instrumentation.splices, message = "splices")
        }

    /**
     * Changing slot A's content recomposes A and not B; changing A's geometry recomposes
     * neither.
     */
    @Test
    fun one_slot_recomposes_alone() =
        runComposeUiTest {
            val counts = mutableMapOf("a" to 0, "b" to 0)
            var tint by mutableStateOf(value = SlotBlue)
            var x by mutableFloatStateOf(value = 10f)
            setContent {
                Canvas100(svg = BASE) {
                    Slot(key = "a", placement = SlotPlacement.Above(id = "base"), geometry = {
                        SlotGeometry(box = Rect(x = x, y = 10f, width = 30f, height = 30f))
                    }) {
                        CountedFill(name = "a", color = tint, counts = counts)
                    }
                    Slot(key = "b", placement = SlotPlacement.Above(id = "base"), geometry = {
                        SlotGeometry(box = Rect(x = 10f, y = 60f, width = 30f, height = 30f))
                    }) {
                        CountedFill(name = "b", color = Color.Red, counts = counts)
                    }
                }
            }
            waitForIdle()
            val a = counts.getValue(key = "a")
            val b = counts.getValue(key = "b")

            tint = Color.Yellow
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(x = 25f, y = 25f, expected = Color.Yellow, tolerance = TOLERANCE, what = "A's new content")
            assertEquals(
                expected = a + 1,
                actual = counts.getValue(key = "a"),
                message = "A recomposed once for its content",
            )
            assertEquals(
                expected = b,
                actual = counts.getValue(key = "b"),
                message = "B did not recompose for A's content",
            )

            x = 50f
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(x = 65f, y = 25f, expected = Color.Yellow, tolerance = TOLERANCE, what = "A moved")
            assertEquals(
                expected = a + 1,
                actual = counts.getValue(key = "a"),
                message = "A did not recompose for its geometry",
            )
            assertEquals(
                expected = b,
                actual = counts.getValue(key = "b"),
                message = "B did not recompose for A's geometry",
            )
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val WARMUP_FRAMES = 10
private const val FRAMES = 60
private const val MOVE_START = 10f
private const val MOVE_STEP = 0.5f
private const val BASE =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/></svg>"""

/** Solid content that alternates blue and yellow on every frame. */
@Composable
private fun Blinker() {
    val frames by produceState(initialValue = 0) {
        while (true) {
            withFrameMillis { value++ }
        }
    }
    Fill(
        color =
            if (frames % 2 == 0) {
                SlotBlue
            } else {
                Color.Yellow
            },
    )
}

/** Fills with [color] and counts each recomposition under [name]. */
@Composable
private fun CountedFill(
    name: String,
    color: Color,
    counts: MutableMap<String, Int>,
) {
    SideEffect { counts[name] = counts.getValue(key = name) + 1 }
    Fill(color = color)
}
