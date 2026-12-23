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
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Slot changes stay off the template path and recompose only the slot that changed. */
@OptIn(ExperimentalTestApi::class)
class SlotRecompositionTest {
    /**
     * R26: 60 frames of animated slot content, then 60 frames of a moving slot, draw the
     * template 0 times and run no projection and no splice. The slot pixels still follow both
     * changes, captures included, so on this platform a layer's content and property changes
     * refresh without a parent redraw.
     */
    @Test
    fun content_and_geometry_change_do_not_redraw_template() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var x by mutableFloatStateOf(MOVE_START)
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(BASE) {
                        Slot("blink", SlotPlacement.Above("base"), geometry = { SlotGeometry(Rect(10f, 10f, 30f, 30f)) }) { Blinker() }
                        Slot("move", SlotPlacement.Above("base"), geometry = { SlotGeometry(Rect(x, 60f, 30f, 30f)) }) { Fill(SlotBlue) }
                    }
                }
            }
            repeat(WARMUP_FRAMES) { mainClock.advanceTimeByFrame() }
            val draws = instrumentation.templateDraws
            val projections = instrumentation.projections
            val splices = instrumentation.splices
            pixels("c").assertColorAt(20f, 75f, SlotBlue, TOLERANCE, "moving slot at its start")

            repeat(FRAMES) { mainClock.advanceTimeByFrame() }
            val blink = pixels("c").at(25f, 25f)
            mainClock.advanceTimeByFrame()
            assertNotEquals(blink, pixels("c").at(25f, 25f), "the animated content refreshed")
            repeat(FRAMES) { frame ->
                x = MOVE_START + frame * MOVE_STEP
                mainClock.advanceTimeByFrame()
            }
            val after = pixels("c")
            after.assertColorAt(20f, 75f, Color.Green, TOLERANCE, "moving slot left its start")
            after.assertColorAt(65f, 75f, SlotBlue, TOLERANCE, "moving slot at its end")

            assertEquals(draws, instrumentation.templateDraws, "template draws")
            assertEquals(projections, instrumentation.projections, "projections")
            assertEquals(splices, instrumentation.splices, "splices")
        }

    /**
     * R27: changing slot A's content recomposes A and not B; changing A's geometry recomposes
     * neither.
     */
    @Test
    fun one_slot_recomposes_alone() =
        runComposeUiTest {
            val counts = mutableMapOf("a" to 0, "b" to 0)
            var tint by mutableStateOf(SlotBlue)
            var x by mutableFloatStateOf(10f)
            setContent {
                Canvas100(BASE) {
                    Slot("a", SlotPlacement.Above("base"), geometry = { SlotGeometry(Rect(x, 10f, 30f, 30f)) }) {
                        CountedFill("a", tint, counts)
                    }
                    Slot("b", SlotPlacement.Above("base"), geometry = { SlotGeometry(Rect(10f, 60f, 30f, 30f)) }) {
                        CountedFill("b", Color.Red, counts)
                    }
                }
            }
            waitForIdle()
            val a = counts.getValue("a")
            val b = counts.getValue("b")

            tint = Color.Yellow
            waitForIdle()
            pixels("c").assertColorAt(25f, 25f, Color.Yellow, TOLERANCE, "A's new content")
            assertEquals(a + 1, counts.getValue("a"), "A recomposed once for its content")
            assertEquals(b, counts.getValue("b"), "B did not recompose for A's content")

            x = 50f
            waitForIdle()
            pixels("c").assertColorAt(65f, 25f, Color.Yellow, TOLERANCE, "A moved")
            assertEquals(a + 1, counts.getValue("a"), "A did not recompose for its geometry")
            assertEquals(b, counts.getValue("b"), "B did not recompose for A's geometry")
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
    val frames by produceState(0) {
        while (true) {
            withFrameMillis { value++ }
        }
    }
    Fill(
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
    SideEffect { counts[name] = counts.getValue(name) + 1 }
    Fill(color)
}
